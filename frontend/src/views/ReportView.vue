<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="年度报告"
    purpose="生成中/成功/失败三态；三格式分别下载；归档须标注当时的指标口径版本。"
    task-ref="plan 6.3"
    :constraints="[
      '归档必须记录生成时的口径版本，否则后续无法解释数字差异（plan 11.4）',
    ]"
  />
</template>
