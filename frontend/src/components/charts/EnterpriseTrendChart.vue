<script setup lang="ts">
import { computed } from 'vue'
import type { EChartsOption } from 'echarts'
import BaseChart from '@/components/BaseChart.vue'
import type { MetricVO, TrendVO } from '@/types/api.generated'

/**
 * MET-04 / MET-06 企业需求趋势（tasks 6.3.7）。
 *
 * <p><b>登记偏差</b>：`/analysis/trends` 固定返回 MET-01 的序列（见 `api/metrics.ts`），
 * 后端没有 MET-04/06 的独立趋势端点。因此本组件在没有传入 TrendVO 时停在
 * 「无数据」空态，不画一条空白坐标轴、也不造 0 值曲线来假装端点可用。
 */
const props = withDefaults(
  defineProps<{
    metric?: MetricVO | null
    trend?: TrendVO | null
    metricCode?: 'MET-04' | 'MET-06'
    loading?: boolean
    error?: string | null
  }>(),
  { metric: null, trend: null, metricCode: 'MET-04', loading: false, error: null },
)

const emit = defineEmits<{
  (e: 'update:metricCode', value: 'MET-04' | 'MET-06'): void
}>()

function palette(): string[] {
  if (typeof document === 'undefined') return []
  const root = document.documentElement
  const read = (name: string) => getComputedStyle(root).getPropertyValue(name).trim()
  return [read('--ti-color-primary'), read('--ti-color-success')]
}

const points = computed(() =>
  (props.trend?.points ?? []).filter((p) => !p.reason && Number.isFinite(p.value)),
)

const metricReason = computed(() => {
  if (!props.metric) return null
  const value: unknown = props.metric.value
  const broken =
    value === null || value === undefined || typeof value !== 'number' || Number.isNaN(value)
  return broken ? props.metric.reason || '缺少必要数据，无法得出结论' : null
})

const reason = computed(() =>
  metricReason.value ??
  ((props.trend?.points?.length ?? 0) > 0 && points.value.length === 0
    ? props.trend?.message || '各期口径均不成立，无法绘制趋势'
    : null),
)

const chartValue = computed(() => (reason.value ? null : undefined))
const version = computed(() => props.metric?.calculatorVersion || '未提供')

/** 无数据时不返回 option，BaseChart 直接走「无数据」空态而不是空坐标轴。 */
const option = computed<EChartsOption | null>(() => {
  if (reason.value || points.value.length === 0 || !props.trend) return null
  return {
    color: palette(),
    tooltip: { trigger: 'axis' },
    grid: { left: 56, right: 16, top: 16, bottom: 32 },
    xAxis: { type: 'category', data: points.value.map((p) => p.period) },
    yAxis: { type: 'value' },
    series: [
      {
        name: '企业需求数',
        type: 'line',
        data: points.value.map((p) => p.value),
      },
    ],
  }
})

function switchTo(value: 'MET-04' | 'MET-06'): void {
  if (value !== props.metricCode) emit('update:metricCode', value)
}
</script>

<template>
  <section class="block">
    <div class="controls" role="group" aria-label="企业趋势指标">
      <button type="button" :class="{ active: metricCode === 'MET-04' }" @click="switchTo('MET-04')">
        MET-04 季度新增
      </button>
      <button type="button" :class="{ active: metricCode === 'MET-06' }" @click="switchTo('MET-06')">
        MET-06 企业趋势
      </button>
    </div>

    <div v-if="loading" class="state">正在加载…</div>
    <div v-else-if="error" class="state state--error">加载失败：{{ error }}</div>
    <BaseChart
      v-else
      :option="option"
      :value="chartValue"
      :reason="reason"
      empty-text="无数据"
      :height="260"
    >
      <template #title>企业需求趋势</template>
      <template #caliber>口径版本：{{ version }} · 趋势端点固定返回 MET-01，本指标暂无独立序列</template>
    </BaseChart>
  </section>
</template>

<style scoped>
/* 分段控件：轨道底 + 白色浮起的当前项，比「两个描边按钮并排」更像一个二选一 */
.controls {
  display: inline-flex;
  gap: 2px;
  margin-bottom: var(--ti-space-3);
  padding: 2px;
  background: var(--ti-color-bg-hover);
  border-radius: var(--el-border-radius-base);
}

.controls button {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
  background: transparent;
  border: 0;
  border-radius: var(--ti-radius-sm);
  padding: 4px var(--ti-space-3);
  cursor: pointer;
  transition:
    background var(--ti-motion-fast) ease,
    color var(--ti-motion-fast) ease;
}

.controls button:hover {
  color: var(--ti-color-text);
}

.controls button.active {
  color: var(--ti-color-text);
  background: var(--ti-color-bg-elevated);
  box-shadow: var(--ti-shadow-sm);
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
</style>
