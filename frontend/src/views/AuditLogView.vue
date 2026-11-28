<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="审计日志"
    purpose="只读查询与导出；界面无编辑/删除入口。"
    task-ref="plan 6.3"
    :constraints="[
      '审计日志只增不删（REQ-36）',
      '查询与导出本身也是审计对象',
    ]"
  />
</template>
