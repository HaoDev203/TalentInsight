<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="个人信息"
    purpose="本人改密（plan 7.4）。"
    task-ref="plan 6.3"
    :constraints="[
      '路由在 /profile 而不在 /system/* 下：六角色均可达，菜单可见性 ≠ 安全边界（plan 7.1）',
    ]"
  />
</template>
