<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { homePath } from '@/router/home'

/**
 * 无权限页（6.1.3）：手改 URL 越权访问时的落地页。
 *
 * <p>只做提示，不做裁决：菜单过滤与路由守卫都是可见性/体验层，
 * 真正的权限边界在网关与服务端（40301 由 `request.ts` 统一分流）。
 */
const route = useRoute()
const router = useRouter()
const user = useUserStore()

const fromPath = computed(() =>
  typeof route.query.from === 'string' ? route.query.from : '',
)
const roleText = computed(() => user.roles.join('、') || '未分配角色')

/**
 * 回「这个角色能进的第一页」，而不是写死看板。
 *
 * <p>写死 `/dashboard` 会让安全管理员、审计员每点一次「返回」就被守卫再判一次越权、
 * 再弹回本页——看起来像页面卡死。
 */
function goHome(): void {
  void router.push(homePath(user.roles))
}
</script>

<template>
  <div class="no-permission">
    <div class="card">
      <p class="code">403</p>
      <h1 class="title">无权限访问</h1>
      <p class="desc">当前账号的角色不在该页面的可访问范围内。</p>
      <p v-if="fromPath" class="path">请求路径：{{ fromPath }}</p>
      <p class="hint">当前角色：{{ roleText }}</p>
      <p class="hint">
        菜单按角色过滤只控制可见性，不是安全边界；越权访问由本页给出提示，
        真正的权限裁决仍在服务端。
      </p>
      <el-button type="primary" @click="goHome">返回可访问的首页</el-button>
    </div>
  </div>
</template>

<style scoped>
.no-permission {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100%;
  padding: var(--ti-space-5);
  background: var(--ti-color-bg);
}

.card {
  width: 460px;
  padding: var(--ti-space-6);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-lg);
  box-shadow: var(--ti-shadow-md);
}

.code {
  margin: 0;
  font-size: 40px;
  font-weight: 700;
  color: var(--ti-color-primary);
}

.title {
  margin: var(--ti-space-2) 0;
  font-size: var(--ti-font-xl);
}

.desc {
  margin: 0 0 var(--ti-space-3);
  color: var(--ti-color-text-secondary);
}

.path,
.hint {
  margin: 0 0 var(--ti-space-2);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-disabled);
  word-break: break-all;
}

.el-button {
  margin-top: var(--ti-space-3);
}
</style>
