<script setup lang="ts">
import { computed } from 'vue'
import type { EChartsOption } from 'echarts'
import BaseChart from '@/components/BaseChart.vue'
import type { MetricVO, TrendVO } from '@/types/api.generated'

/**
 * MET-01 岗位需求趋势（tasks 6.3.4）：季度按天、年度按月。
 *
 * <p><b>不画 0 值曲线。</b>`TrendVO_Point.reason` 非空的点表示该期口径不成立，
 * 后端给的 0 不是「需求为零」而是「算不出来」，这里直接剔除，不落到 series 里。
 * 全部点都不可用时退到不可计算态，显示 `message`；一个点都没有则走空态，
 * 绝不生成一条全 0 的假折线让坐标轴看起来「有数据」。
 *
 * <p>本组件不取数：取数由页面在切换粒度时统一发起，首屏不额外发请求。
 */
const props = withDefaults(
  defineProps<{
    metric?: MetricVO | null
    trend?: TrendVO | null
    granularity?: 'quarter' | 'year'
    loading?: boolean
    error?: string | null
  }>(),
  { metric: null, trend: null, granularity: 'quarter', loading: false, error: null },
)

const emit = defineEmits<{
  (e: 'update:granularity', value: 'quarter' | 'year'): void
}>()

/** 画布不认 var()，从 :root 的计算值读语义色；组件内不写死色值。 */
function palette(): string[] {
  if (typeof document === 'undefined') return []
  const root = document.documentElement
  const read = (name: string) => getComputedStyle(root).getPropertyValue(name).trim()
  return [read('--ti-color-primary'), read('--ti-color-success')]
}

const points = computed(() => props.trend?.points ?? [])
const usablePoints = computed(() => points.value.filter((p) => !p.reason && Number.isFinite(p.value)))

/** 指标本身不可计算时以原因文案覆盖，不显示数值。 */
const metricReason = computed(() => {
  if (!props.metric) return null
  const value: unknown = props.metric.value
  const broken =
    value === null || value === undefined || typeof value !== 'number' || Number.isNaN(value)
  return broken ? props.metric.reason || '缺少必要数据，无法得出结论' : null
})

/** 有点但因口径全被剔除：用后端 message 登记为不可计算，而不是空态。 */
const reason = computed(() =>
  metricReason.value ??
  (points.value.length > 0 && usablePoints.value.length === 0
    ? props.trend?.message || '各期口径均不成立，无法绘制趋势'
    : null),
)

const chartValue = computed(() => (reason.value ? null : undefined))
const version = computed(() => props.metric?.calculatorVersion || '未提供')
const emptyText = computed(() =>
  props.granularity === 'quarter' ? '当前季度粒度下无趋势数据' : '当前年度粒度下无趋势数据',
)

const option = computed<EChartsOption | null>(() => {
  if (reason.value || usablePoints.value.length === 0 || !props.trend) return null
  return {
    color: palette(),
    tooltip: { trigger: 'axis' },
    grid: { left: 56, right: 16, top: 16, bottom: 32 },
    xAxis: { type: 'category', data: usablePoints.value.map((p) => p.period) },
    yAxis: { type: 'value' },
    series: [
      {
        name: '岗位需求数',
        type: 'line',
        data: usablePoints.value.map((p) => p.value),
        symbol: 'circle',
      },
    ],
  }
})

function switchTo(value: 'quarter' | 'year'): void {
  if (value !== props.granularity) emit('update:granularity', value)
}
</script>

<template>
  <section class="block">
    <div class="controls" role="group" aria-label="趋势粒度">
      <button type="button" :class="{ active: granularity === 'quarter' }" @click="switchTo('quarter')">
        季度（按天）
      </button>
      <button type="button" :class="{ active: granularity === 'year' }" @click="switchTo('year')">
        年度（按月）
      </button>
    </div>

    <div v-if="loading" class="state">正在加载…</div>
    <div v-else-if="error" class="state state--error">加载失败：{{ error }}</div>
    <BaseChart
      v-else
      :option="option"
      :value="chartValue"
      :reason="reason"
      :empty-text="emptyText"
      :height="260"
    >
      <template #title>岗位需求趋势</template>
      <template #caliber>口径版本：{{ version }} · 粒度 {{ granularity === 'quarter' ? '季度按天' : '年度按月' }}</template>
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
