<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="质量台账"
    purpose="质量评分卡与问题台账；待处理优先，处理后仍可溯源。"
    task-ref="plan 6.3"
    :constraints="[
      '处理后的问题不得从台账消失，只改状态（AC-12）',
    ]"
  />
</template>
