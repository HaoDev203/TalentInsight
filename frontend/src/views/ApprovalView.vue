<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="授权审批"
    purpose="申请与生效分离，二级审批；驳回须填理由；申请态不生效。"
    task-ref="plan 6.3"
    :constraints="[
      '申请态不生效：审批通过前不得产生实际授权',
      '驳回必须填理由',
    ]"
  />
</template>
