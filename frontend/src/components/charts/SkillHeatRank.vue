<script setup lang="ts">
import { computed } from 'vue'
import type { EChartsOption } from 'echarts'
import BaseChart from '@/components/BaseChart.vue'
import type { MetricVO } from '@/types/api.generated'

/**
 * MET-07 技能热度排行（tasks 6.3.8 / AC-50）。
 *
 * <p><b>满分 100 明示。</b>热度是按权重合成的分数，坐标轴上限固定 100，
 * 并在图外写清「满分 100」；超过满分或为负的分数只告警、不静默截断，
 * 否则「权重调错了」会被画成一张看起来正常的图。
 */
interface HeatItem {
  name: string
  score: number
}

const props = withDefaults(
  defineProps<{
    metric?: MetricVO | null
    items?: HeatItem[]
    loading?: boolean
    error?: string | null
  }>(),
  { metric: null, items: () => [], loading: false, error: null },
)

function palette(): string[] {
  if (typeof document === 'undefined') return []
  const root = document.documentElement
  const read = (name: string) => getComputedStyle(root).getPropertyValue(name).trim()
  return [read('--ti-color-primary'), read('--ti-color-warning')]
}

const usableItems = computed(() => props.items.filter((i) => Number.isFinite(i.score)))
const outOfRange = computed(() => usableItems.value.filter((i) => i.score < 0 || i.score > 100))

const reason = computed(() => {
  if (!props.metric) return null
  const value: unknown = props.metric.value
  const broken =
    value === null || value === undefined || typeof value !== 'number' || Number.isNaN(value)
  return broken ? props.metric.reason || '权重未配置或样本不足，热度不可计算' : null
})

const chartValue = computed(() => (reason.value ? null : undefined))
const version = computed(() => props.metric?.calculatorVersion || '未提供')

const option = computed<EChartsOption | null>(() => {
  if (reason.value || usableItems.value.length === 0) return null
  return {
    color: palette(),
    tooltip: { trigger: 'axis' },
    grid: { left: 112, right: 24, top: 16, bottom: 32 },
    xAxis: { type: 'value', min: 0, max: 100 },
    yAxis: { type: 'category', data: usableItems.value.map((i) => i.name) },
    series: [
      {
        name: '热度',
        type: 'bar',
        data: usableItems.value.map((i) => i.score),
      },
    ],
  }
})
</script>

<template>
  <section class="block">
    <p class="scale">热度满分 100（权重合成分，非百分比）</p>

    <div v-if="loading" class="state">正在加载…</div>
    <div v-else-if="error" class="state state--error">加载失败：{{ error }}</div>
    <BaseChart
      v-else
      :option="option"
      :value="chartValue"
      :reason="reason"
      empty-text="暂无技能热度数据"
      :height="260"
    >
      <template #title>技能热度排行</template>
      <template #caliber>口径版本：{{ version }}</template>
    </BaseChart>

    <p v-if="outOfRange.length" class="warning" role="status">
      有 {{ outOfRange.length }} 项评分超出 0~100，未做截断，请核对权重配置。
    </p>
  </section>
</template>

<style scoped>
.scale {
  margin: 0 0 var(--ti-space-3);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.state {
  padding: var(--ti-space-6) var(--ti-space-3);
  text-align: center;
  color: var(--ti-color-text-disabled);
  font-size: var(--ti-font-sm);
}

.state--error {
  color: var(--ti-color-danger-text);
  background: var(--ti-color-danger-bg);
  border-radius: var(--ti-radius-sm);
}

.warning {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-2) var(--ti-space-3);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-warning-text);
  background: var(--ti-color-warning-bg);
  border-radius: var(--ti-radius-sm);
}
</style>
