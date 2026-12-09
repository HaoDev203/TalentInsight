<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { changePassword, me } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import { ROLE_LABELS, SCOPE_LABELS } from '@/types'
import type { MeResponse } from '@/types/api.generated'
import { useAsync } from '@/composables/useAsync'

/**
 * 个人信息（tasks 6.11.6 / 6.11.9 / 6.11.10 / SCN-09 / REQ-33 / REQ-51 / AC-40 / AC-76-77 / plan 7.4）。
 *
 * <p><b>改密从 v5.10 起真可用。</b>此前 `AuthController` 只有 login / me，页面只能把按钮禁用、
 * 摆一句「后端未提供改密端点」——那句话在界面上挂了很久，而根因是 `spec` 里根本没有
 * 「账号可自行改密」这条需求（v3.18 补了 REQ-51 / AC-76 / AC-77）。现在表单三项
 * （原密码 / 新密码 / 确认新密码）提交到 `PUT /system/auth/password`。
 *
 * <p><b>确认框只在前端比、不进请求体</b>：两次输入是否一致是输入体验问题，不是契约问题。
 * 放进契约就要回答「不一致报哪个码」，而后端即使收到不一致的两次输入也无从判断哪次是真的。
 *
 * <p><b>成功后先清本地会话再跳登录。</b>后端不返回新令牌，也没有吊销表（P-99）——旧令牌在
 * 有效期内仍可用，但页面不该替用户留着它。「改完密还留着旧会话」最容易让人以为改的是别人的密码。
 *
 * <p><b>失败不清会话、不提示成功。</b>原密码错、新密码过短都会原样显示服务端文案；
 * 清掉会话会让人以为「改成功了却登不进去」，而真实原因是原密码打错了。
 *
 * <p><b>展示名是可选 UI 态（P-68）。</b>后端 `LoginResponse` / `MeResponse` 都没有
 * `displayName`；本地展示名由登录表单的 username 兜底，再退到 userId，不是契约字段，
 * 页面上「未提供」只描述本地态，不冒充后端字段。
 *
 * <p>本地会话（sessionStorage）与服务端 `GET /system/auth/me` 的对账收敛为
 * 账号信息区的一行核验状态（一致 / 不一致 / 失败可重试），不再整块重复展示两份字段；
 * 改密表单收进弹窗（2026-12-09 用户裁决：表单不裸露在页面上），入口在「安全设置」。
 */
const router = useRouter()
const route = useRoute()
const user = useUserStore()
const session = useAsync<MeResponse>((signal) => me(signal))
const state = session.state

function load(): void {
  void session.run()
}

onMounted(() => {
  load()
  // 顶栏「修改密码」带 ?action=password 进来：直接弹开改密弹窗，省一次找入口
  if (route.query.action === 'password') {
    openPwdDialog()
  }
})

const localRoles = computed(() =>
  user.roles.length > 0
    ? user.roles.map((code) => ROLE_LABELS[code] ?? code).join('、')
    : '未返回角色',
)
const localScope = computed(() =>
  user.dataScope ? (SCOPE_LABELS[user.dataScope] ?? user.dataScope) : '未指定',
)

const sessionEmpty = computed(() => {
  const data = state.value.data
  if (!data) return false
  return !data.userId && (data.roles ?? []).length === 0 && !data.dataScope
})

/**
 * 服务端核验结果：本地会话（登录时写入）与 `/me` 返回是否一致。
 * null = 尚无服务端数据；true = 一致；false = 不一致（提示重新登录，不自动清会话）。
 */
const verified = computed<null | boolean>(() => {
  const data = state.value.data
  if (!data) return null
  const sameId = String(data.userId ?? '') === String(user.userId ?? '')
  const sameRoles = (data.roles ?? []).join(',') === user.roles.join(',')
  const sameScope = String(data.dataScope ?? '') === String(user.dataScope ?? '')
  return sameId && sameRoles && sameScope
})

/** 身份卡头像：展示名首字符；没有展示名时退到用户标识，再退成通用字符。 */
const avatarText = computed(() => (user.displayName || user.userId || '?').slice(0, 1).toUpperCase())

const roleChips = computed(() =>
  user.roles.length > 0
    ? user.roles.map((code) => ROLE_LABELS[code] ?? code)
    : ['未返回角色'],
)

const pwd = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })
const pwdError = ref('')
const pwdSubmitting = ref(false)
const pwdOpen = ref(false)

function openPwdDialog(): void {
  pwd.oldPassword = ''
  pwd.newPassword = ''
  pwd.confirmPassword = ''
  pwdError.value = ''
  pwdOpen.value = true
}

function closePwdDialog(): void {
  pwdOpen.value = false
  pwdError.value = ''
}

/**
 * 提交改密。
 *
 * <p>三项都在本地先拦一道：**空值与两次不一致根本不该发请求**——发出去也只能拿回一个
 * 参数错误，还多花一次往返。真正的强度校验（8~64 位）留给后端：前端再写一份就会出现
 * 「界面放行、接口拒绝」的两套口径，而改一次策略要改两个地方。
 */
async function onChangePassword(): Promise<void> {
  pwdError.value = ''
  if (!pwd.oldPassword) {
    pwdError.value = '请填写原密码'
    return
  }
  if (!pwd.newPassword) {
    pwdError.value = '请填写新密码'
    return
  }
  if (pwd.newPassword !== pwd.confirmPassword) {
    pwdError.value = '两次输入的新密码不一致，请重新输入'
    return
  }

  pwdSubmitting.value = true
  try {
    await changePassword({ oldPassword: pwd.oldPassword, newPassword: pwd.newPassword })
    pwd.oldPassword = ''
    pwd.newPassword = ''
    pwd.confirmPassword = ''
    ElMessage.success('密码已修改，请用新密码重新登录')
    // 后端不返回新令牌、也不吊销旧令牌（P-99）：清掉本地会话是本页唯一能做的诚实动作
    user.clear()
    await router.push('/login')
  } catch (err) {
    // 不吞错、不清会话：服务端说「原密码错误」就得让人看到原文
    pwdError.value = err instanceof Error ? err.message : '修改密码失败'
  } finally {
    pwdSubmitting.value = false
  }
}
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">个人信息</h2>
      <p class="subtitle">查看账号身份与安全设置；修改密码请通过「安全设置」入口。</p>
    </header>

    <!-- 身份卡：页面主视觉，一眼确认「我是谁、能看什么」 -->
    <section class="section identity">
      <div class="avatar" aria-hidden="true">{{ avatarText }}</div>
      <div class="identity-main">
        <p class="identity-name">{{ user.displayName || '未提供展示名' }}</p>
        <div class="identity-chips">
          <span v-for="role in roleChips" :key="role" class="chip">{{ role }}</span>
          <span class="chip chip--scope">{{ localScope }}</span>
        </div>
        <p class="identity-id">用户标识：{{ user.userId || '未提供' }}</p>
      </div>
    </section>

    <section class="section">
      <div class="section-head">
        <h3 class="section-title">账号信息</h3>
        <button type="button" class="btn" :disabled="state.loading" @click="load">刷新</button>
      </div>
      <dl class="kv">
        <dt>展示名</dt><dd>{{ user.displayName || '未提供' }}</dd>
        <dt>用户标识</dt><dd>{{ user.userId || '未提供' }}</dd>
        <dt>角色</dt><dd>{{ localRoles }}</dd>
        <dt>数据范围</dt><dd>{{ localScope }}</dd>
      </dl>

      <!-- 服务端核验：把「本地会话 vs 服务端会话」的对账结果收敛为一行状态 -->
      <p v-if="state.loading" class="state">正在与服务端核验会话…</p>
      <p v-else-if="state.error" class="state state--error">
        会话核验失败：{{ state.error }}
        <button type="button" class="btn-link" @click="load">重试</button>
      </p>
      <p v-else-if="sessionEmpty" class="state state--empty">
        服务端未返回会话信息，请点「刷新」重新获取。
      </p>
      <p v-else-if="verified === true" class="state state--ok" role="status">
        ✓ 已通过服务端核验，本地登录信息与服务端一致
      </p>
      <p v-else-if="verified === false" class="state state--error" role="status">
        ⚠ 本地登录信息与服务端返回不一致，请退出后重新登录
      </p>
      <p v-else class="state state--empty">尚无核验结果，请点「刷新」。</p>
    </section>

    <section class="section">
      <h3 class="section-title">安全设置</h3>
      <div class="security-row">
        <div class="security-info">
          <p class="security-name">登录密码</p>
          <p class="hint">
            定期更换密码有助于保护账号安全；新密码长度 8~64 位，修改成功后需用新密码重新登录。
          </p>
        </div>
        <button type="button" class="btn-primary" @click="openPwdDialog">修改密码</button>
      </div>
    </section>

    <!-- 修改密码：弹窗承载，成功后清会话回登录页 -->
    <div v-if="pwdOpen" class="mask" @click.self="closePwdDialog">
      <div class="dialog" role="dialog" aria-modal="true" aria-label="修改密码">
        <header class="dialog-head">
          <h3 class="dialog-title">修改密码</h3>
          <button type="button" class="btn-close" aria-label="关闭修改密码弹窗" @click="closePwdDialog">
            ×
          </button>
        </header>
        <p class="hint">
          原密码校验通过后才会写入；密码只以散列形式保存，页面与日志都不会回显。
        </p>
        <form class="pwd-form" @submit.prevent="onChangePassword">
          <label class="field">
            <span class="field-label">原密码</span>
            <input
              v-model="pwd.oldPassword"
              type="password"
              autocomplete="current-password"
              :disabled="pwdSubmitting"
            />
          </label>
          <label class="field">
            <span class="field-label">新密码</span>
            <input
              v-model="pwd.newPassword"
              type="password"
              autocomplete="new-password"
              :disabled="pwdSubmitting"
            />
          </label>
          <label class="field">
            <span class="field-label">确认新密码</span>
            <input
              v-model="pwd.confirmPassword"
              type="password"
              autocomplete="new-password"
              :disabled="pwdSubmitting"
            />
          </label>
          <p v-if="pwdError" class="state state--error" role="alert">{{ pwdError }}</p>
          <footer class="dialog-foot">
            <button type="button" class="btn" :disabled="pwdSubmitting" @click="closePwdDialog">
              取消
            </button>
            <button type="submit" class="btn-primary" :disabled="pwdSubmitting">
              {{ pwdSubmitting ? '正在保存…' : '保存新密码' }}
            </button>
          </footer>
        </form>
      </div>
    </div>
  </section>
</template>

<style scoped>
.page {
  max-width: 960px;
}

.head {
  margin-bottom: var(--ti-space-4);
}

.title {
  margin: 0;
  font-size: var(--ti-font-xl);
}

.subtitle,
.hint {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.section {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
  margin-bottom: var(--ti-space-4);
}

.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.section-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

/* ---- 身份卡 ---- */
.identity {
  display: flex;
  align-items: center;
  gap: var(--ti-space-4);
}

.avatar {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 56px;
  height: 56px;
  flex: 0 0 56px;
  border-radius: 50%;
  background: var(--ti-color-primary);
  color: var(--ti-color-text-inverse);
  font-size: var(--ti-font-2xl);
  font-weight: 600;
}

.identity-main {
  min-width: 0;
}

.identity-name {
  margin: 0;
  font-size: var(--ti-font-xl);
  font-weight: 600;
}

.identity-chips {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  flex-wrap: wrap;
  margin-top: var(--ti-space-2);
}

.chip {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 var(--ti-space-2);
  border-radius: 999px;
  background: var(--ti-color-primary-bg);
  color: var(--ti-color-primary);
  font-size: var(--ti-font-xs);
  font-weight: 600;
  white-space: nowrap;
}

.chip--scope {
  background: var(--ti-color-info-bg);
  color: var(--ti-color-info-text);
}

.identity-id {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

/* ---- 账号信息 ---- */
.kv {
  display: grid;
  grid-template-columns: 120px 1fr;
  gap: var(--ti-space-2) var(--ti-space-3);
  margin: var(--ti-space-3) 0 0;
  font-size: var(--ti-font-md);
}

.kv dt {
  color: var(--ti-color-text-secondary);
  font-size: var(--ti-font-sm);
}

.kv dd {
  margin: 0;
  color: var(--ti-color-text);
}

/* ---- 安全设置 ---- */
.security-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-3);
}

.security-name {
  margin: 0;
  font-size: var(--ti-font-md);
  font-weight: 600;
}

/* ---- 按钮 ---- */
.btn {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-primary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-3);
  cursor: pointer;
  justify-self: start;
}

.btn:disabled {
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-hover);
  border-color: var(--ti-color-border);
  cursor: not-allowed;
}

.btn-primary {
  font: inherit;
  color: var(--ti-color-text-inverse);
  background: var(--ti-color-primary);
  border: 1px solid var(--ti-color-primary);
  border-radius: var(--ti-radius-sm);
  cursor: pointer;
  flex: 0 0 auto;
  box-shadow: var(--ti-shadow-brand);
}

.btn-link {
  font: inherit;
  color: var(--ti-color-primary);
  background: transparent;
  border: 0;
  text-decoration: underline;
  cursor: pointer;
}

.state {
  margin: var(--ti-space-3) 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.state--error {
  color: var(--ti-color-danger-text);
}

.state--ok {
  color: var(--ti-color-success-text);
}

.state--empty {
  color: var(--ti-color-text-disabled);
}

/* ---- 修改密码弹窗：与全站弹层同源 ---- */
.mask {
  position: fixed;
  inset: 0;
  z-index: 20;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--ti-space-4);
  background: rgba(9, 30, 66, 0.55);
}

.dialog {
  width: 100%;
  max-width: 440px;
  max-height: 90vh;
  overflow-y: auto;
  background: var(--ti-color-bg-elevated);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-lg);
  padding: var(--ti-space-5);
}

.dialog-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ti-space-3);
}

.dialog-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.btn-close {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  flex: 0 0 24px;
  border: 0;
  border-radius: var(--ti-radius-sm);
  background: transparent;
  color: var(--ti-color-text-disabled);
  font-size: 16px;
  line-height: 1;
  cursor: pointer;
}

.btn-close:hover {
  color: var(--ti-color-text);
  background: var(--ti-color-bg-hover);
}

.pwd-form {
  display: grid;
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-3);
}

.field {
  display: grid;
  gap: var(--ti-space-1);
}

.field-label {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.field input {
  font: inherit;
  font-size: var(--ti-font-md);
  padding: var(--ti-space-2) var(--ti-space-3);
  color: var(--ti-color-text);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-sm);
}

.field input:disabled {
  background: var(--ti-color-bg-hover);
  color: var(--ti-color-text-disabled);
}

.dialog-foot {
  display: flex;
  justify-content: flex-end;
  gap: var(--ti-space-2);
  margin-top: var(--ti-space-2);
}

@media (max-width: 560px) {
  .dialog {
    max-width: 92vw;
  }

  .identity {
    align-items: flex-start;
  }

  .security-row {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
