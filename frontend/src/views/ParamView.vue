<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="参数与字典"
    purpose="参数的显示须带 isConfirmed；未确认项不得作为验收依据。"
    task-ref="plan 6.3"
    :constraints="[
      '未确认参数不得作为验收依据（plan 11.4），界面必须标出',
    ]"
  />
</template>
