<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="待归一区"
    purpose="归一建议按命中依据排序（D-11），支持批量确认与键盘操作。"
    task-ref="plan 6.3"
    :constraints="[
      '必须展示命中依据，不能只给一个候选名称（D-11）',
      '批量确认是写操作，需二次确认并留操作人与时间',
    ]"
  />
</template>
