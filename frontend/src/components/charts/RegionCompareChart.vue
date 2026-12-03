<script setup lang="ts">
import { computed } from 'vue'
import type { EChartsOption } from 'echarts'
import BaseChart from '@/components/BaseChart.vue'
import type { MetricVO, RegionDrilldownVO } from '@/types/api.generated'

/**
 * MET-08 区域需求对比（tasks 6.3.8 / AC-51）：省 / 市两级切换。
 *
 * <p>省级只画一个合计柱，市级画 `RegionDrilldownVO.cities`；两级切换由父组件
 * 决定是否真正发起 `getRegionDrilldown`，本组件不在挂载时自行取数。
 * `singleNode` 与 `warnings` 原样显示，不静默取整、不把告警吞成空态。
 */
const props = withDefaults(
  defineProps<{
    metric?: MetricVO | null
    drilldown?: RegionDrilldownVO | null
    level?: 'province' | 'city'
    loading?: boolean
    error?: string | null
  }>(),
  { metric: null, drilldown: null, level: 'province', loading: false, error: null },
)

const emit = defineEmits<{
  (e: 'update:level', value: 'province' | 'city'): void
}>()

function palette(): string[] {
  if (typeof document === 'undefined') return []
  const root = document.documentElement
  const read = (name: string) => getComputedStyle(root).getPropertyValue(name).trim()
  return [read('--ti-color-primary'), read('--ti-color-success')]
}

const warnings = computed(() => props.drilldown?.warnings ?? [])
const singleNode = computed(() => props.drilldown?.singleNode ?? false)

/** 严格解析：无法解析的计数不折成 0，直接不画该柱并登记说明。 */
const cityBars = computed(() => {
  const cities = props.drilldown?.cities ?? []
  return {
    labels: cities.map((c) => c.city),
    values: cities.map((c) => Number(c.count)),
    invalid: cities.filter((c) => !Number.isFinite(Number(c.count))).length,
  }
})

const provinceValue = computed(() => {
  const raw = props.drilldown?.provinceTotal
  const value = Number(raw)
  return Number.isFinite(value) && raw !== '' && raw != null ? value : null
})

const reason = computed(() => {
  if (!props.metric) return null
  const value: unknown = props.metric.value
  const broken =
    value === null || value === undefined || typeof value !== 'number' || Number.isNaN(value)
  return broken ? props.metric.reason || '缺少必要数据，无法得出结论' : null
})

const chartValue = computed(() => (reason.value ? null : undefined))
const version = computed(() => props.metric?.calculatorVersion || '未提供')

const option = computed<EChartsOption | null>(() => {
  if (reason.value || !props.drilldown) return null
  if (props.level === 'province') {
    if (provinceValue.value === null) return null
    return {
      color: palette(),
      tooltip: { trigger: 'axis' },
      grid: { left: 96, right: 16, top: 16, bottom: 32 },
      xAxis: { type: 'value' },
      yAxis: { type: 'category', data: [props.drilldown.province] },
      series: [{ name: '需求数', type: 'bar', data: [provinceValue.value] }],
    }
  }
  const valid = cityBars.value.values.filter((v) => Number.isFinite(v))
  if (valid.length === 0) return null
  return {
    color: palette(),
    tooltip: { trigger: 'axis' },
    grid: { left: 96, right: 16, top: 16, bottom: 32 },
    xAxis: { type: 'value' },
    yAxis: { type: 'category', data: cityBars.value.labels },
    series: [{ name: '需求数', type: 'bar', data: cityBars.value.values }],
  }
})

function switchTo(value: 'province' | 'city'): void {
  if (value !== props.level) emit('update:level', value)
}
</script>

<template>
  <section class="block">
    <div class="controls" role="group" aria-label="区域层级">
      <button type="button" :class="{ active: level === 'province' }" @click="switchTo('province')">
        省级
      </button>
      <button type="button" :class="{ active: level === 'city' }" @click="switchTo('city')">
        市级
      </button>
    </div>

    <div v-if="loading" class="state">正在加载…</div>
    <div v-else-if="error" class="state state--error">加载失败：{{ error }}</div>
    <BaseChart
      v-else
      :option="option"
      :value="chartValue"
      :reason="reason"
      empty-text="暂无区域对比数据，请先选择省份"
      :height="260"
    >
      <template #title>区域需求对比</template>
      <template #caliber>口径版本：{{ version }}</template>
    </BaseChart>

    <div v-if="warnings.length" class="warning" role="status">
      <p v-for="(w, i) in warnings" :key="i">后端告警：{{ w }}</p>
    </div>
    <p v-if="singleNode" class="note">
      当前区域为单节点，后端未给出市级拆分；仅显示省级合计，不做取整。
    </p>
    <p v-if="cityBars.invalid" class="note">
      有 {{ cityBars.invalid }} 个市级计数无法解析，未折成零值。
    </p>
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

.warning,
.note {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-2) var(--ti-space-3);
  font-size: var(--ti-font-sm);
  border-radius: var(--ti-radius-sm);
}

.warning {
  color: var(--ti-color-warning-text);
  background: var(--ti-color-warning-bg);
}

.warning p {
  margin: 0;
}

.note {
  color: var(--ti-color-text-secondary);
  background: var(--ti-color-info-bg);
}
</style>
