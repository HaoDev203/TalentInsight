<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="技能分析"
    purpose="热度榜、趋势与单技能 Top N 同现（共现次数/支持度，D-31）。"
    task-ref="plan 6.3"
    :constraints="[
      '关联分析限单技能 Top N（D-31）',
      '不显示紧缺指数（D-23）',
    ]"
  />
</template>
