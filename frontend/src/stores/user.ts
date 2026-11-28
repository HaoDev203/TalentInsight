import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import type { DataScope, LoginResult, RoleCode } from '@/types'

/**
 * 当前用户态（tasks 1.5.5）：令牌、角色、数据范围。
 *
 * <p><b>令牌存 sessionStorage 而不是 localStorage：</b>本项目是校内单机部署的多角色系统，
 * 同一台机器常被不同账号轮换使用（教师用完成绩系统、管理员接着录参数）。
 * localStorage 会让「上一个人的会话」留在浏览器里，关掉标签页也不清。
 *
 * <p><b>这里不做权限裁决。</b>角色只用于渲染菜单与按钮的**可见性**（plan 7.1），
 * 真正的边界在网关与服务端的数据范围校验。前端藏起来的菜单，改一行 JS 就能看见——
 * 把它当安全边界是错的。
 */
export const useUserStore = defineStore('user', () => {
  const STORAGE_KEY = 'ti.token'

  const token = ref<string>(sessionStorage.getItem(STORAGE_KEY) ?? '')
  const roles = ref<RoleCode[]>([])
  const dataScope = ref<DataScope>('GRANTED')
  const displayName = ref<string>('')

  const isLoggedIn = computed(() => token.value.length > 0)

  const roleLabels = computed(() => roles.value)

  function hasRole(...expected: RoleCode[]): boolean {
    return expected.some((r) => roles.value.includes(r))
  }

  /** 登录成功后落态。令牌与角色一并写入，刷新页面不掉登录。 */
  function setSession(result: LoginResult): void {
    token.value = result.token
    roles.value = result.roles
    dataScope.value = result.dataScope
    displayName.value = result.displayName
    sessionStorage.setItem(STORAGE_KEY, result.token)
  }

  /** 清空会话。401 与主动退出都走这里，避免两处清态漏掉某个字段。 */
  function clear(): void {
    token.value = ''
    roles.value = []
    dataScope.value = 'GRANTED'
    displayName.value = ''
    sessionStorage.removeItem(STORAGE_KEY)
  }

  return { token, roles, dataScope, displayName, isLoggedIn, roleLabels, hasRole, setSession, clear }
})
