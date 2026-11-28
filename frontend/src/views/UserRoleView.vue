<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="账号与角色"
    purpose="账号与角色维护；冲突授权即时提示违反的约束。"
    task-ref="plan 6.3"
    :constraints="[
      '三员分立：任一账号不得同时持有系统管理员、安全管理员、审计员的核心权限（BI-07、D-27）',
    ]"
  />
</template>
