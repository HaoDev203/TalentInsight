<script setup lang="ts">
import { computed } from 'vue'
import type { EChartsOption } from 'echarts'
import BaseChart from '@/components/BaseChart.vue'
import type { MetricVO } from '@/types/api.generated'

/**
 * MET-03 AI 相关岗位占比（tasks 6.3.6 / AC-47 / D-35）。
 *
 * <p><b>PP 是百分点差值，不是百分比增长率。</b>`deltaType=PP`、`delta=6.2`
 * 只显示「+6.2 PP」；写成「增长 6.2%」会把两个占比相减读成相对增幅，
 * 结论完全不同。全组件任何文案都不出现「增长」二字与百分号。
 *
 * <p>未判定数单独成行：`MetricVO.trackBreakdown` 是 `unknown`，后端未登记其结构；
 * 取不到就明写「未提供」，不拿 0 冒充「没有未判定样本」。
 */
const props = withDefaults(
  defineProps<{
    metric?: MetricVO | null
    loading?: boolean
    error?: string | null
  }>(),
  { metric: null, loading: false, error: null },
)

function palette(): string[] {
  if (typeof document === 'undefined') return []
  const root = document.documentElement
  const read = (name: string) => getComputedStyle(root).getPropertyValue(name).trim()
  return [read('--ti-color-primary'), read('--ti-color-info')]
}

const rawValue = computed<unknown>(() => props.metric?.value)
const uncomputable = computed(() => {
  if (!props.metric) return false
  const v = rawValue.value
  return v === null || v === undefined || typeof v !== 'number' || Number.isNaN(v)
})

/** 未提供 metric 时走 BaseChart 空态，不能对 undefined 调 toFixed 把空态渲染崩。 */
const valueText = computed(() => {
  const raw = rawValue.value
  return typeof raw === 'number' && Number.isFinite(raw) ? raw.toFixed(2) : ''
})

function round(delta: number): number {
  return Number(delta.toFixed(2))
}

/** PP 只给「数值 + PP」；同比/环比保留中文码，同样不加百分号。 */
const deltaText = computed(() => {
  const m = props.metric
  if (!m || uncomputable.value) return ''
  const type = (m.deltaType ?? '').trim()
  if (!type || typeof m.delta !== 'number' || !Number.isFinite(m.delta)) return ''
  const rounded = round(m.delta)
  const num = `${rounded > 0 ? '+' : ''}${rounded}`
  return type === 'PP' ? `${num} PP` : `${type} ${num}`
})

const undecided = computed(() => {
  const raw = props.metric?.trackBreakdown
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return '未提供'
  const value = (raw as Record<string, unknown>).undecided
  return typeof value === 'number' && Number.isFinite(value) ? String(value) : '未提供'
})

const version = computed(() => props.metric?.calculatorVersion || '未提供')
const reason = computed(() =>
  uncomputable.value ? props.metric?.reason || '缺少必要数据，无法得出结论' : null,
)

const option = computed<EChartsOption | null>(() => {
  const m = props.metric
  if (!m || uncomputable.value || !Number.isFinite(m.targetRate)) return null
  return {
    color: palette(),
    tooltip: { trigger: 'axis' },
    grid: { left: 56, right: 16, top: 16, bottom: 32 },
    xAxis: { type: 'category', data: ['本期占比', '目标值'] },
    yAxis: { type: 'value' },
    series: [
      {
        name: '占比对照',
        type: 'bar',
        data: [rawValue.value as number, m.targetRate],
      },
    ],
  }
})
</script>

<template>
  <section class="block">
    <div v-if="loading" class="state">正在加载…</div>
    <div v-else-if="error" class="state state--error">加载失败：{{ error }}</div>
    <template v-else>
      <div v-if="metric && !uncomputable" class="figures">
        <p class="value">{{ valueText }}</p>
        <p v-if="deltaText" class="pp">{{ deltaText }}</p>
        <p class="undecided">未判定数：{{ undecided }}</p>
      </div>
      <BaseChart
        :option="option"
        :value="uncomputable ? null : undefined"
        :reason="reason"
        empty-text="暂无占比对照数据"
        :height="200"
      >
        <template #title>AI 相关岗位占比</template>
        <template #caliber>口径版本：{{ version }}</template>
      </BaseChart>
    </template>
  </section>
</template>

<style scoped>
.figures {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: var(--ti-space-3);
  margin-bottom: var(--ti-space-3);
}

.value {
  margin: 0;
  font-size: var(--ti-font-2xl);
  font-weight: 600;
  color: var(--ti-color-text);
  font-variant-numeric: tabular-nums;
}

.pp {
  margin: 0;
  font-size: var(--ti-font-md);
  font-weight: 600;
  color: var(--ti-color-info-text);
  background: var(--ti-color-info-bg);
  border-radius: var(--ti-radius-sm);
  padding: 2px var(--ti-space-2);
}

.undecided {
  margin: 0;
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
</style>
