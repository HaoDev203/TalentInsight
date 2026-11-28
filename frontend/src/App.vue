<script setup lang="ts">
/**
 * 根组件（tasks 1.5.8）。
 *
 * 只做一件事：把当前路由渲染出来。布局在 `layouts/AdminLayout.vue`，
 * 不放在这里——登录页不该套管理端侧栏，二者是并列路由而非父子。
 */
</script>

<template>
  <router-view />
</template>
