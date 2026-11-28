<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="课程更新建议"
    purpose="教师提交建议须附依据，专业负责人审批，同一人不可自批。"
    task-ref="plan 6.3"
    :constraints="[
      '提交必须附依据，空依据不得提交',
      '同一人不得既提交又审批（三员分立，D-27）',
    ]"
  />
</template>
