<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Lock, User } from '@element-plus/icons-vue'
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
 *
 * <p>2026-12-08 风格对齐：左右分屏。左侧深蓝品牌面，右侧浅底表单。
 * **只改模板与 scoped 样式，登录逻辑一律未动**。
 * <p>2026-12-09 去模板化：品牌副标题改正常字距中文、按钮去掉尾随箭头与装饰辉光、
 * 机构名不再用中点串；深蓝品牌面作为全站唯一一处大色块保留。
 * <p><b>品牌面不摆统计数字。</b>参考图左栏有「128,640 / 326 / 28,416」三组数字，
 * 但登录页无鉴权、拿不到任何后端指标，写死就是伪造数据（BI-12 同类问题）。
 * 改为 spec 已登记的「数据底座 + AI 分析能力 + 教学资源 + 年度服务」四位一体能力块，
 * 保留同样的版面节奏，不放一个无来源的数值。同理，参考图的「记住我 / 忘记密码」
 * 没有对应后端契约，不做成点了没反应的假控件。
 */
const router = useRouter()
const route = useRoute()
const user = useUserStore()

const form = reactive({ username: '', password: '' })
const submitting = ref(false)

/**
 * 角色 → 首屏。未登记角色一律回看板，不猜、不挑一个权限更大的页面。
 *
 * <p><b>没有「安全管理员」这一项</b>：该角色自 v3.22 起已裁撤（spec 4.1 用户裁决），
 * 枚举里不再有 `SEC_ADMIN`。即便旧令牌里带着这个字符串，也会落到本表的兜底
 * （`role → 未知 → '/dashboard'`），由路由守卫按 `meta.roles` 判越权后转 `/403`，
 * 不会凭一个已删的角色码进到任何业务页。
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

/** 四位一体：来自 spec 第 1 章「数据底座 + AI 分析能力 + 教学资源 + 年度服务」，不是编的指标。 */
const CAPABILITIES = [
  { label: '数据底座', desc: '岗位与技能' },
  { label: 'AI 分析能力', desc: '需求预测' },
  { label: '教学资源', desc: '课程与专业' },
  { label: '年度服务', desc: '决策支撑' },
] as const
</script>

<template>
  <div class="login">
    <aside class="brand-panel">
      <header class="brand-top">
        <span class="brand-mark" aria-hidden="true">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round">
            <path d="M4 20V8l8-4 8 4v12" />
            <path d="M9 20v-5h6v5" />
            <path d="M8 10h.01M12 10h.01M16 10h.01" />
            <path d="M3 20h18" />
          </svg>
        </span>
        <span class="brand-copy">
          <span class="brand-name">产业人才智库</span>
          <span class="brand-en">人才需求预测系统</span>
        </span>
      </header>

      <div class="brand-body">
        <p class="badge">
          <span class="badge-dot" aria-hidden="true"></span>
          南京工业职业技术大学 计算机与软件学院
        </p>
        <h1 class="hero">产业数据库与<br />人才需求预测系统</h1>
        <p class="lede">
          面向全国软件服务业的产业人才数据库，以真实产业人才数据驱动专业建设，
          使人才培养与软件产业岗位、技能需求保持动态同步。
        </p>

        <div class="caps">
          <div v-for="cap in CAPABILITIES" :key="cap.label" class="cap">
            <span class="cap-label">{{ cap.label }}</span>
            <span class="cap-desc">{{ cap.desc }}</span>
          </div>
        </div>
      </div>

      <footer class="brand-foot">© 2026 产业人才智库</footer>
    </aside>

    <main class="form-panel">
      <div class="form-wrap">
        <h2 class="welcome">欢迎登录</h2>
        <p class="welcome-sub">请输入校内统一账号与密码</p>

        <el-form label-position="top" class="login-form" @submit.prevent="onLogin">
          <el-form-item label="账号">
            <el-input
              v-model="form.username"
              :prefix-icon="User"
              placeholder="请输入账号"
              autocomplete="username"
            />
          </el-form-item>
          <el-form-item label="密码">
            <el-input
              v-model="form.password"
              :prefix-icon="Lock"
              type="password"
              placeholder="请输入密码"
              show-password
              autocomplete="current-password"
            />
          </el-form-item>
          <el-button type="primary" class="submit" :loading="submitting" @click="onLogin">
            登录
          </el-button>
        </el-form>

        <p class="fine">
          请使用校内统一账号登录，如需协助请联系系统管理员<br />
          南京工业职业技术大学 产业数据库与人才需求预测系统
        </p>
      </div>
    </main>
  </div>
</template>

<style scoped>
/*
 * 登录页（2026-12-08 风格对齐）。
 *
 * <p>左右分栏：左侧 46% 深蓝品牌面，右侧浅灰蓝表单面。深蓝面上叠三层——
 * 底部青绿辉光、26px 网格纹理、海军蓝渐变，亮度都压得很低，只负责质感不抢字。
 * 卡片式登录框被去掉：参考图的表单直接落在浅底上，没有「又套一张白卡」的塑料感。
 */
.login {
  display: flex;
  min-height: 100%;
  background: var(--ti-color-bg);
}

.brand-panel {
  position: relative;
  flex: 0 0 46%;
  min-width: 420px;
  overflow: hidden;
  color: var(--ti-brand-text);
  background:
    radial-gradient(760px 520px at 16% 112%, var(--ti-brand-glow), transparent 62%),
    repeating-linear-gradient(0deg, var(--ti-brand-grid) 0 1px, transparent 1px 26px),
    repeating-linear-gradient(90deg, var(--ti-brand-grid) 0 1px, transparent 1px 26px),
    linear-gradient(160deg, var(--ti-brand-navy-top) 0%, var(--ti-brand-navy-bottom) 100%);
}

.brand-top {
  position: absolute;
  top: 32px;
  left: 40px;
  display: flex;
  align-items: center;
  gap: 10px;
}

.brand-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  flex: 0 0 36px;
  border: 1px solid var(--ti-brand-line);
  border-radius: var(--ti-radius-md);
  background: var(--ti-brand-panel);
  color: #e3eeff;
}

.brand-mark svg {
  width: 20px;
  height: 20px;
}

.brand-copy {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.brand-name {
  font-size: var(--ti-font-lg);
  font-weight: 700;
  letter-spacing: 0.8px;
}

.brand-en {
  font-size: 11px;
  color: var(--ti-brand-text-faint);
}

.brand-body {
  position: absolute;
  top: 26%;
  left: 40px;
  right: 40px;
}

.badge {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-2);
  height: 24px;
  margin: 0;
  padding: 0 10px;
  border: 1px solid var(--ti-brand-panel-border);
  border-radius: 999px;
  background: var(--ti-brand-panel);
  font-size: 10px;
  color: var(--ti-brand-text-dim);
}

.badge-dot {
  width: 6px;
  height: 6px;
  flex: 0 0 6px;
  border-radius: 50%;
  background: var(--ti-brand-accent);
}

.hero {
  margin: 22px 0 16px;
  font-size: clamp(28px, 3vw, 40px);
  font-weight: 700;
  line-height: 1.26;
  letter-spacing: -1px;
  color: var(--ti-brand-text);
}

.lede {
  max-width: 430px;
  margin: 0;
  font-size: var(--ti-font-md);
  line-height: 1.85;
  color: var(--ti-brand-text-dim);
}

/* 四位一体能力块：占参考图三块统计卡的位置，但不含任何无来源的数值 */
.caps {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--ti-space-2);
  margin-top: 30px;
}

.cap {
  display: flex;
  flex-direction: column;
  gap: 5px;
  padding: 12px 10px;
  border: 1px solid var(--ti-brand-panel-border);
  border-radius: var(--ti-radius-md);
  background: var(--ti-brand-panel);
}

.cap-label {
  font-size: var(--ti-font-sm);
  font-weight: 600;
  color: var(--ti-brand-text);
  white-space: nowrap;
}

.cap-desc {
  font-size: 10px;
  color: var(--ti-brand-text-faint);
  white-space: nowrap;
}

.brand-foot {
  position: absolute;
  bottom: 28px;
  left: 40px;
  font-size: 10px;
  color: var(--ti-brand-text-faint);
}

.form-panel {
  flex: 1 1 auto;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--ti-space-6);
  background:
    radial-gradient(600px 400px at 100% 0%, rgba(13, 95, 179, 0.04), transparent 65%),
    var(--ti-color-bg);
}

.form-wrap {
  width: 320px;
  max-width: 100%;
}

.welcome {
  font-size: 22px;
  font-weight: 700;
  letter-spacing: -0.4px;
  color: var(--ti-color-text);
}

.welcome-sub {
  margin: 6px 0 28px;
  font-size: var(--ti-font-sm);
  line-height: 1.6;
  color: var(--ti-color-text-secondary);
}

.login-form {
  margin-bottom: 0;
}

/* 主按钮做满宽并抬高一档：登录页只有一个动作，不需要「次要按钮」的克制 */
.submit {
  width: 100%;
  height: 38px;
  margin-top: var(--ti-space-1);
  font-size: var(--ti-font-md);
  font-weight: 600;
}

.fine {
  margin: 22px 0 0;
  font-size: 10px;
  line-height: 1.9;
  text-align: center;
  color: var(--ti-color-text-disabled);
}

@media (max-width: 900px) {
  .brand-panel {
    display: none;
  }

  .form-panel {
    padding: var(--ti-space-5);
  }
}
</style>
