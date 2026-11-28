<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="课程与知识点"
    purpose="左侧课程树、右侧知识点与标签；未关联标签单独标出。"
    task-ref="plan 6.3"
    :constraints="[
      '未关联标签必须单独可见，不能混在已关联列表里',
    ]"
  />
</template>
