<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { login } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import type { RouteMeta } from '@/router'

/**
 * 登录页（tasks 6.1.2）：账号密码 → 真实 `/system/auth/login` → 按角色跳首屏。
 *
 * <p><b>开发期六角色直通入口（DEV_ROLES / devEnter）已删除</b>：
 * 它绕过鉴权即可进管理端，Phase 4 已有真实登录接口，留着就是安全事故。
 *
 * <p><b>失败文案不在这里写，也不在这里 try/catch 吞掉</b>：后端对「账号不存在 /
 * 密码错 / 停用账号」返回逐字相同的文案（防用户名枚举），由 `request.ts` 按业务码
 * 统一 Toast；本页只负责停掉 loading，不 catch 后再弹自定义文案、不把失败当成功继续渲染。
 * 表单未填的本地提示与服务端失败是两回事，不在此列。
 *
 * <p><b>展示名不是后端字段</b>：`LoginResponse` 没有 `displayName`（P-68），
 * 用登录表单的 `username` 兜底，由 `stores/user` 存为可选 UI 态，不伪造契约字段。
 */
const router = useRouter()
const route = useRoute()
const user = useUserStore()

const form = reactive({ username: '', password: '' })
const submitting = ref(false)

/**
 * 角色 → 首屏。未登记角色一律回看板，不猜、不挑一个权限更大的页面。
 *
 * <p><b>SEC_ADMIN 不再单列</b>：它原先唯一的入口 `/system/approvals` 已随授权审批
 * 整块裁撤（后端无 Controller、前端无页面，spec v2.7）。此时若仍指向该路径，
 * 安全管理员一登录就落到 404→看板，白屏一闪；直接走兜底更诚实。
 */
const FIRST_SCREEN: Record<string, string> = {
  SYS_ADMIN: '/system/users',
  AUDITOR: '/system/audit-logs',
  MAJOR_LEADER: '/resource/curriculum-gap',
  TEACHER: '/dashboard',
  DATA_ANALYST: '/dashboard',
}

function firstScreen(roles: string[]): string {
  for (const role of roles) {
    const target = FIRST_SCREEN[role]
    if (target) {
      return target
    }
  }
  return '/dashboard'
}

/**
 * 401 带回的 `redirect` 只在「该角色确实能访问」时才采用，
 * 否则按角色跳首屏——避免手改一个越权 URL 后靠登录把越权拦截绕过去。
 */
function targetPath(roles: string[]): string {
  const redirect = route.query.redirect
  if (typeof redirect === 'string' && redirect.startsWith('/')) {
    const allowed = (router.resolve(redirect).meta as Partial<RouteMeta>).roles
    if (!allowed || allowed.length === 0 || allowed.some((r) => roles.includes(r))) {
      return redirect
    }
  }
  return firstScreen(roles)
}

async function onLogin(): Promise<void> {
  if (!form.username || !form.password) {
    ElMessage.warning('请填写账号与密码')
    return
  }
  submitting.value = true
  try {
    const result = await login({ username: form.username, password: form.password })
    user.setSession(result, form.username)
    await router.push(targetPath(result.roles))
  } finally {
    // 只停 loading：不 catch、不吞掉 rejection，错误提示由 request.ts 统一给出
    submitting.value = false
  }
}
</script>

<template>
  <div class="login">
    <div class="login-card">
      <header class="login-head">
        <span class="mark">TI</span>
        <div>
          <h1 class="title">TalentInsight</h1>
          <p class="subtitle">产业数据库与人才需求分析</p>
        </div>
      </header>

      <el-form label-position="top" class="login-form" @submit.prevent="onLogin">
        <el-form-item label="账号">
          <el-input v-model="form.username" placeholder="请输入账号" autocomplete="username" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input
            v-model="form.password"
            type="password"
            placeholder="请输入密码"
            show-password
            autocomplete="current-password"
          />
        </el-form-item>
        <el-button type="primary" class="submit" :loading="submitting" @click="onLogin">登录</el-button>
      </el-form>
    </div>
  </div>
</template>

<style scoped>
/*
 * 登录页是全站第一屏：底色给两层极淡主色光晕，交代「这是一个数据平台」，
 * 但亮度压在 10% 以内，不抢表单。卡片居中偏上，视线先落在 Logo 再落到输入框。
 */
.login {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100%;
  padding: var(--ti-space-5);
  background:
    radial-gradient(900px 520px at 12% -10%, rgba(26, 81, 201, 0.12), transparent 62%),
    radial-gradient(760px 460px at 104% 108%, rgba(91, 143, 249, 0.14), transparent 58%),
    var(--ti-color-bg);
}

.login-card {
  position: relative;
  width: 420px;
  overflow: hidden;
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-lg);
  box-shadow: var(--ti-shadow-lg);
  padding: calc(var(--ti-space-6) + var(--ti-space-1)) var(--ti-space-6) var(--ti-space-6);
}

/* 卡片顶边的主色细条：与侧栏选中条、按钮渐变同源，让「品牌」在整页反复出现 */
.login-card::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 3px;
  background: var(--ti-gradient-brand);
}

.login-head {
  display: flex;
  align-items: center;
  gap: var(--ti-space-3);
  margin-bottom: var(--ti-space-5);
}

.mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  flex: 0 0 44px;
  border-radius: var(--ti-radius-md);
  background: var(--ti-gradient-brand);
  box-shadow: var(--ti-shadow-brand);
  color: var(--ti-color-text-inverse);
  font-size: var(--ti-font-md);
  font-weight: 700;
  letter-spacing: 0.5px;
}

.title {
  font-size: 22px;
  letter-spacing: -0.3px;
}

.subtitle {
  margin: 2px 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.login-form {
  margin-bottom: 0;
}

/* 主按钮做满宽并抬高一档：登录页只有一个动作，不需要「次要按钮」的克制 */
.submit {
  width: 100%;
  height: 42px;
  margin-top: var(--ti-space-2);
  font-size: var(--ti-font-md);
  font-weight: 600;
  letter-spacing: 2px;
}
</style>
