<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="紧缺分析"
    purpose="以课程覆盖缺口为口径（D-32），可下钻到技能与原文。"
    task-ref="plan 6.3"
    :constraints="[
      '紧缺口径 = 课程覆盖缺口，不是「招聘人数多」（D-32）',
      '无「紧缺指数」列、无状态分级（D-23）',
    ]"
  />
</template>
