<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { CHANGE_PASSWORD_UNAVAILABLE, me } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import { ROLE_LABELS, SCOPE_LABELS } from '@/types'
import type { MeResponse } from '@/types/api.generated'
import { useAsync } from '@/composables/useAsync'

/**
 * 个人信息（tasks 6.11.6 / SCN-09 / REQ-33 / AC-40 / plan 7.4）。
 *
 * <p><b>改密端点缺失，禁用不造表单。</b>`AuthController` 只有 login / me（6.11.6 尚未落
 * Controller），`auth.ts` 的 `changePassword()` 显式不可用。本页把按钮置为 disabled 并摆出原因，
 * 不渲染旧口令 / 新口令输入框——那只能往不存在的 URL 提交或在前端假装改密成功。
 * 「旧口令失效、新口令符合 5.2.7 策略」的判据因此无法联调，登记偏差。
 *
 * <p><b>展示名是可选 UI 态（P-68）。</b>后端 `LoginResponse` / `MeResponse` 都没有
 * `displayName`；本地展示名由登录表单的 username 兜底，再退到 userId，不是契约字段，
 * 页面里明确标注，避免被读成后端返回的姓名。
 *
 * <p>本地会话（sessionStorage）与服务端 `GET /system/auth/me` 分两处展示：前者不需要网络，
 * 后者按 `useAsync` 的加载 / 错误 / 空 / 数据四态呈现，不把取数失败折叠成「未登录」。
 */
const user = useUserStore()
const session = useAsync<MeResponse>((signal) => me(signal))
const state = session.state

function load(): void {
  void session.run()
}

onMounted(load)

const localRoles = computed(() =>
  user.roles.length > 0
    ? user.roles.map((code) => ROLE_LABELS[code] ?? code).join('、')
    : '未返回角色',
)
const localScope = computed(() =>
  user.dataScope ? (SCOPE_LABELS[user.dataScope] ?? user.dataScope) : '未指定',
)

const serverRoles = computed(() => {
  const roles = state.value.data?.roles ?? []
  return roles.length > 0
    ? roles.map((code) => ROLE_LABELS[code] ?? code).join('、')
    : '服务端未返回角色信息'
})
const serverScope = computed(() => {
  const scope = state.value.data?.dataScope ?? ''
  return scope ? (SCOPE_LABELS[scope] ?? scope) : '服务端未返回数据范围'
})

const sessionEmpty = computed(() => {
  const data = state.value.data
  if (!data) return false
  return !data.userId && (data.roles ?? []).length === 0 && !data.dataScope
})
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">个人信息</h2>
      <p class="subtitle">
        展示当前会话的身份、角色与数据范围；改密端点缺失，按钮禁用并说明原因。
      </p>
    </header>

    <section class="section">
      <h3 class="section-title">本地会话</h3>
      <p class="hint">
        来自 <code>sessionStorage</code> 的登录会话态，不需要网络请求；令牌不在页面展示。
        菜单可见性只减少误点，不作安全边界（plan 7.1）。
      </p>
      <dl class="kv">
        <dt>用户标识</dt><dd><code>{{ user.userId || '未提供' }}</code></dd>
        <dt>展示名</dt><dd>{{ user.displayName || '未提供' }}</dd>
        <dt>角色</dt><dd>{{ localRoles }}</dd>
        <dt>数据范围</dt><dd>{{ localScope }}</dd>
      </dl>
      <p class="hint">
        展示名是前端可选 UI 态（P-68）：后端 <code>LoginResponse</code> / <code>MeResponse</code>
        均无此字段，由登录表单的 username 兜底，不是后端契约字段。
      </p>
    </section>

    <section class="section">
      <div class="section-head">
        <h3 class="section-title">服务端当前会话 · GET /system/auth/me</h3>
        <button type="button" class="btn" :disabled="state.loading" @click="load">刷新</button>
      </div>
      <p class="hint">
        身份来自网关注入的头，响应不含令牌；<code>MeResponse</code> 只有 userId / roles / dataScope 三项。
      </p>

      <p v-if="state.loading" class="state">正在读取服务端会话…</p>
      <p v-else-if="state.error" class="state state--error">
        会话读取失败：{{ state.error }}
        <button type="button" class="btn-link" @click="load">重试</button>
      </p>
      <p v-else-if="sessionEmpty" class="state state--empty">
        服务端未返回有效会话信息（三项均为空）。空结果不推断为「未登录」或「无权限」，也不补造字段。
      </p>
      <p v-else-if="!state.data" class="state state--empty">尚无服务端会话数据，请点「刷新」重新取一次。</p>
      <dl v-else class="kv">
        <dt>用户标识</dt><dd><code>{{ state.data?.userId || '未提供' }}</code></dd>
        <dt>角色</dt><dd>{{ serverRoles }}</dd>
        <dt>数据范围</dt><dd>{{ serverScope }}</dd>
      </dl>
    </section>

    <section class="notice">
      <p class="notice-title">修改密码不可用</p>
      <p class="notice-text">{{ CHANGE_PASSWORD_UNAVAILABLE }}</p>
      <p class="notice-text">
        本页不渲染改密表单：没有可提交的端点，任何「保存成功」都只能是伪造。
        6.11.6「改密后重新登录、旧口令失效、新口令符合 5.2.7 策略」登记为剩余偏差。
      </p>
      <button type="button" class="btn" disabled>修改密码（不可用）</button>
    </section>

    <section class="section">
      <h3 class="section-title">路由与可见性</h3>
      <p class="hint">
        本页路由是 <code>/profile</code>，不在 <code>/system/*</code> 下：六角色均可达；
        菜单可见性 ≠ 安全边界（plan 7.1），真正的裁决在网关鉴权与服务端数据范围校验。
      </p>
    </section>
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

.section,
.notice {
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

.btn {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-primary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-3);
  cursor: pointer;
}

.btn:disabled {
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-hover);
  border-color: var(--ti-color-border);
  cursor: not-allowed;
}

.btn-link {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-primary);
  background: transparent;
  border: 0;
  padding: 0 var(--ti-space-1);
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

.state--empty {
  color: var(--ti-color-text-disabled);
}

.notice {
  margin-top: var(--ti-space-3);
  border-left: 3px solid var(--ti-color-warning);
  background: var(--ti-color-warning-bg);
}

.notice-title {
  margin: 0 0 var(--ti-space-2);
  font-size: var(--ti-font-lg);
  font-weight: 600;
  color: var(--ti-color-warning-text);
}

.notice-text {
  margin: 0 0 var(--ti-space-2);
  font-size: var(--ti-font-md);
  color: var(--ti-color-warning-text);
}

code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--ti-font-xs);
  background: var(--ti-color-bg-hover);
  padding: 1px 4px;
  border-radius: var(--ti-radius-sm);
}
</style>
