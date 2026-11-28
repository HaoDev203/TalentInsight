<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="课程缺口分析"
    purpose="筛选（区域/时间/Top N）→ 缺口方向卡片 → 下钻标签与岗位明细。"
    task-ref="plan 6.3"
    :constraints="[
      '三种状态都要有界面：正常 / 依据不足（写明缺什么）/ 分析不可用（AC-34、AC-35）',
      '缺口结论不是审批对象——页内只给「去提交课程更新建议」的跳转，不放「确认」按钮',
      '路由在 /resource/ 而接口在 /api/v1/analysis/，前缀不同是刻意的（plan 6.3 第 6 条）',
    ]"
  />
</template>
