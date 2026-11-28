<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="项目案例"
    purpose="项目案例与知识点多对多维护；覆盖率作为页内 Tab，不单开路由（D-30、D-32）。"
    task-ref="plan 6.3"
    :constraints="[
      '覆盖率 Tab 显示分子/分母/未关联标签数（D-32）',
      '覆盖率是页内 Tab，不新开路由——两者共用 courseId 筛选维度',
    ]"
  />
</template>
