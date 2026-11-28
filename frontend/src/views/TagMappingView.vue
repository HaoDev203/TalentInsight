<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="标签映射"
    purpose="未映射数量作为待办角标；改选率由建议与确认结果差异统计。"
    task-ref="plan 6.3"
    :constraints="[
      '改选率 = map_suggested_id 与 map_confirmed_* 不一致的比例（R-08）',
    ]"
  />
</template>
