<script setup lang="ts">
import { computed } from 'vue'
import type { EChartsOption } from 'echarts'
import BaseChart from '@/components/BaseChart.vue'
import type { CooccurrenceVO, MetricVO } from '@/types/api.generated'

/**
 * MET-02 技能标签柱状 + 紧缺数下钻（tasks 6.3.5）。
 *
 * <p><b>下钻必须带当前筛选条件。</b>点柱子（这里用等价的可键盘操作的按钮）时，
 * 把 `filters` 整体随 `tagId` 一起回抛，页面据此发起带条件取数；只传 tagId
 * 会让下钻结果退回到「全量时间/全区域」，与柱子上看到的数量对不上。
 *
 * <p><b>D-23</b>：本组件不存在「紧缺等级 / 紧缺指数 / 紧缺状态」字段展示，
 * 只显示标签名、需求数与支持度。
 *
 * <p><b>登记偏差</b>：本轮可用 API 清单没有技能共现取数端点（只有 `CooccurrenceVO`
 * 类型）。`cooccurrence=null` 时柱状区显示空态说明，不造 0 值柱子。
 */
const props = withDefaults(
  defineProps<{
    metric?: MetricVO | null
    cooccurrence?: CooccurrenceVO | null
    filters?: Record<string, string | null>
    loading?: boolean
    error?: string | null
  }>(),
  { metric: null, cooccurrence: null, filters: () => ({}), loading: false, error: null },
)

const emit = defineEmits<{
  (e: 'drilldown', value: { tagId: string; filters: Record<string, string | null> }): void
}>()

function palette(): string[] {
  if (typeof document === 'undefined') return []
  const root = document.documentElement
  const read = (name: string) => getComputedStyle(root).getPropertyValue(name).trim()
  return [read('--ti-color-primary')]
}

const items = computed(() => props.cooccurrence?.items ?? [])
const usableItems = computed(() => items.value.filter((i) => Number.isFinite(i.count) && i.count > 0))

const metricReason = computed(() => {
  if (!props.metric) return null
  const value: unknown = props.metric.value
  const broken =
    value === null || value === undefined || typeof value !== 'number' || Number.isNaN(value)
  return broken ? props.metric.reason || '缺少必要数据，无法得出结论' : null
})

const chartValue = computed(() => (metricReason.value ? null : undefined))
const version = computed(() => props.metric?.calculatorVersion || '未提供')
const filterText = computed(() => {
  const parts = Object.entries(props.filters).filter(([, v]) => v !== null && v !== '')
  return parts.length ? parts.map(([k, v]) => `${k}=${v}`).join('、') : '未设置筛选条件'
})

const option = computed<EChartsOption | null>(() => {
  if (metricReason.value || usableItems.value.length === 0) return null
  return {
    color: palette(),
    tooltip: { trigger: 'axis' },
    grid: { left: 96, right: 16, top: 16, bottom: 32 },
    xAxis: { type: 'value' },
    yAxis: { type: 'category', data: usableItems.value.map((i) => i.name) },
    series: [
      {
        name: '需求数',
        type: 'bar',
        data: usableItems.value.map((i) => i.count),
      },
    ],
  }
})

function drill(tagId: string): void {
  emit('drilldown', { tagId, filters: { ...props.filters } })
}
</script>

<template>
  <section class="block">
    <div v-if="loading" class="state">正在加载…</div>
    <div v-else-if="error" class="state state--error">加载失败：{{ error }}</div>
    <BaseChart
      v-else
      :option="option"
      :value="chartValue"
      :reason="metricReason"
      empty-text="暂无技能共现数据"
      :height="260"
    >
      <template #title>技能标签需求</template>
      <template #caliber>口径版本：{{ version }}</template>
    </BaseChart>

    <p class="filter-note">下钻携带的筛选条件：{{ filterText }}</p>

    <div v-if="usableItems.length" class="drill-list">
      <button v-for="item in usableItems" :key="item.tagId" type="button" @click="drill(item.tagId)">
        下钻：{{ item.name }}（需求数 {{ item.count }}）
      </button>
    </div>
    <p v-else class="hint">暂无可下钻的技能标签；下钻只显示标签名、需求数与支持度（D-23）。</p>
  </section>
</template>

<style scoped>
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

.filter-note,
.hint {
  margin: var(--ti-space-3) 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.drill-list {
  display: flex;
  flex-wrap: wrap;
  gap: var(--ti-space-2);
  margin-top: var(--ti-space-2);
}

.drill-list button {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-primary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-1) var(--ti-space-3);
  cursor: pointer;
}
</style>
