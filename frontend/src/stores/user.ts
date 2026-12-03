import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import type { LoginResult } from '@/types'

/**
 * 当前用户态（tasks 1.5.5 / 6.1.3）：令牌、角色、数据范围。
 *
 * <p><b>令牌存 sessionStorage 而不是 localStorage：</b>本项目是校内单机部署的多角色系统，
 * 同一台机器常被不同账号轮换使用（教师用完成绩系统、管理员接着录参数）。
 * localStorage 会让「上一个人的会话」留在浏览器里，关掉标签页也不清。
 *
 * <p><b>整个会话落 sessionStorage，不只存 token。</b>6.1.3 的守卫要在刷新后仍能按角色
 * 判断越权；只存 token 会让刷新后 `roles` 为空，所有带 `meta.roles` 的路由被判成越权，
 * 整个管理端变成一片「无权限」。`ti.token` 保留为令牌键，角色等元数据存 `ti.session`。
 *
 * <p><b>后端 `LoginResponse` 没有 `displayName`（P-68）。</b>`displayName` 只是**可选**
 * UI 态：由登录表单的 `username` 兜底（再退到 `userId`），不是后端字段。
 * `roles` / `dataScope` 一律按后端原样保存——`dataScope` 是中文码，不折算成前端英文枚举。
 *
 * <p><b>这里不做权限裁决。</b>角色只用于菜单可见性与守卫的「越权提示」（plan 7.1），
 * 真正的边界在网关鉴权与服务端数据范围校验。前端藏起来的菜单，改一行 JS 就能看见。
 */

const TOKEN_KEY = 'ti.token'
const SESSION_KEY = 'ti.session'

interface SessionSnapshot {
  token: string
  roles: string[]
  dataScope: string
  userId: string
  displayName: string
}

/** 恢复会话。报文损坏或 token 与会话不匹配时按「令牌有效、角色未知」处理，不伪造角色。 */
function restore(): SessionSnapshot | null {
  const token = sessionStorage.getItem(TOKEN_KEY)
  if (!token) {
    return null
  }
  const incomplete: SessionSnapshot = {
    token,
    roles: [],
    dataScope: '',
    userId: '',
    displayName: '',
  }
  const raw = sessionStorage.getItem(SESSION_KEY)
  if (!raw) {
    return incomplete
  }
  try {
    const parsed = JSON.parse(raw) as Partial<SessionSnapshot>
    if (parsed.token !== token) {
      return incomplete
    }
    return {
      token,
      roles: Array.isArray(parsed.roles) ? parsed.roles : [],
      dataScope: parsed.dataScope ?? '',
      userId: parsed.userId ?? '',
      displayName: parsed.displayName ?? '',
    }
  } catch {
    return incomplete
  }
}

export const useUserStore = defineStore('user', () => {
  const initial = restore()

  const token = ref<string>(initial?.token ?? '')
  const roles = ref<string[]>(initial?.roles ?? [])
  const dataScope = ref<string>(initial?.dataScope ?? '')
  const userId = ref<string>(initial?.userId ?? '')
  /** 可选 UI 展示名：后端不返回，由 username 兜底（P-68），不是契约字段。 */
  const displayName = ref<string>(initial?.displayName ?? '')

  const isLoggedIn = computed(() => token.value.length > 0)

  const roleLabels = computed(() => roles.value)

  function hasRole(...expected: string[]): boolean {
    return expected.some((r) => roles.value.includes(r))
  }

  /** 登录成功后落态。`username` 只用于 UI 展示名兜底，不进请求、不进令牌。 */
  function setSession(result: LoginResult, username?: string): void {
    const snapshot: SessionSnapshot = {
      token: result.token,
      roles: result.roles,
      dataScope: result.dataScope,
      userId: result.userId,
      displayName: username ?? result.userId,
    }
    token.value = snapshot.token
    roles.value = snapshot.roles
    dataScope.value = snapshot.dataScope
    userId.value = snapshot.userId
    displayName.value = snapshot.displayName
    sessionStorage.setItem(TOKEN_KEY, snapshot.token)
    sessionStorage.setItem(SESSION_KEY, JSON.stringify(snapshot))
  }

  /** 清空会话。401、主动退出、`logout()` 都走这里，避免两处清态漏掉某个字段。 */
  function clear(): void {
    token.value = ''
    roles.value = []
    dataScope.value = ''
    userId.value = ''
    displayName.value = ''
    sessionStorage.removeItem(TOKEN_KEY)
    sessionStorage.removeItem(SESSION_KEY)
  }

  return {
    token,
    roles,
    dataScope,
    userId,
    displayName,
    isLoggedIn,
    roleLabels,
    hasRole,
    setSession,
    clear,
  }
})
