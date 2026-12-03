<script setup lang="ts">
/**
 * 页面占位件（tasks 1.5.4 的「20 条路由可导航到占位页」）。
 *
 * <p>为什么做一个共用件而不是复制 20 份：占位页的价值在于「路由、权限、布局能跑通」，
 * 内容重复 20 遍只会让真正实现时更难删。每个页面把自己的**业务约束**放进
 * `constraints`，这样占位期就能被评审——例如「紧缺页不得出现紧缺指数」（D-23），
 * 写在这里比写在需求文档里更容易在执行时被看到。
 */
defineProps<{
  title: string
  purpose: string
  constraints?: string[]
  /** 该页对应 tasks 的编号，便于评审时回溯 */
  taskRef?: string
}>()
</script>

<template>
  <section class="page">
    <header class="page-head">
      <h2 class="page-title">{{ title }}</h2>
      <span v-if="taskRef" class="page-ref">{{ taskRef }}</span>
    </header>

    <p class="page-purpose">{{ purpose }}</p>

    <div v-if="constraints && constraints.length" class="page-block">
      <p class="block-title">本页约束</p>
      <ul class="block-list">
        <li v-for="item in constraints" :key="item">{{ item }}</li>
      </ul>
    </div>

    <div class="page-block page-block--muted">
      <p class="block-title">当前状态</p>
      <p class="block-note">
        骨架与权限已就位，页面内容在 Phase 6 实现。此处保留路由占位，用于验证菜单渲染、
        路由跳转与布局容器。
      </p>
    </div>
  </section>
</template>

<style scoped>
.page {
  max-width: 960px;
}

.page-head {
  display: flex;
  align-items: baseline;
  gap: var(--ti-space-3);
  margin-bottom: var(--ti-space-2);
}

.page-title {
  font-size: var(--ti-font-xl);
}

.page-ref {
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-disabled);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.page-purpose {
  margin: 0 0 var(--ti-space-5);
  color: var(--ti-color-text-secondary);
  max-width: 68ch;
}

.page-block {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-sm);
  padding: var(--ti-space-4);
  margin-bottom: var(--ti-space-4);
}

.page-block--muted {
  background: transparent;
  border-style: dashed;
}

.block-title {
  margin: 0 0 var(--ti-space-2);
  font-size: var(--ti-font-sm);
  font-weight: 600;
  color: var(--ti-color-text-secondary);
}

.block-list {
  margin: 0;
  padding-left: 18px;
  color: var(--ti-color-text-secondary);
  font-size: var(--ti-font-md);
}

.block-list li {
  margin-bottom: var(--ti-space-1);
}

.block-note {
  margin: 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-disabled);
  max-width: 68ch;
}
</style>
