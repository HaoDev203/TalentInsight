<script setup lang="ts">
import PagePlaceholder from '@/components/PagePlaceholder.vue'
</script>

<template>
  <PagePlaceholder
    title="查询分析"
    purpose="五维组合查询；汇总表与分布图共用一次请求，省→市下钻，合计不一致时显式告警。"
    task-ref="plan 6.3"
    :constraints="[
      '汇总表与分布图必须同源一次请求（BI-11），不得各调一次接口',
      '省→市下钻时若各市之和不等于省级值，必须显式告警，不得静默取其一',
    ]"
  />
</template>
