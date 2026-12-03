<script setup lang="ts">
import { computed } from 'vue'
import DataTable from '@/components/DataTable.vue'
import UncomputableHint from '@/components/UncomputableHint.vue'
import type { DimensionSummaryVO_PositionVO, MetricVO } from '@/types/api.generated'

/**
 * MET-09 岗位明细表（tasks 6.3.9 / AC-52 / D-23）。
 *
 * <p><b>D-23：表头不得出现「紧缺指数」「紧缺状态」两列。</b>紧缺阈值分级已从
 * 领域层移出（tasks 3.4.10），前端不能凭空补回两列并填 0。
 * 这里只有岗位、需求数、同比、同比原因、核心技能五列。
 *
 * <p>同比不可计算时用 `yoyReason` 文案代替数值，不显示 0。
 */
const props = withDefaults(
  defineProps<{
    rows?: DimensionSummaryVO_PositionVO[] | null
    metric?: MetricVO | null
    loading?: boolean
    error?: string | null
  }>(),
  { rows: null, metric: null, loading: false, error: null },
)

const emit = defineEmits<{
  (e: 'sort-change', value: { key: string; order: 'asc' | 'desc' }): void
  (e: 'export'): void
}>()

const columns = [
  { key: 'positionName', label: '岗位名称', sortable: true },
  { key: 'demandCount', label: '需求数', sortable: true },
  { key: 'yoy', label: '同比' },
  { key: 'yoyReason', label: '同比原因' },
  { key: 'coreSkills', label: '核心技能' },
]

const tableRows = computed<Record<string, unknown>[]>(() =>
  (props.rows ?? []).map((r) => {
    const rawYoy: unknown = r.yoy
    return {
      positionName: r.positionName,
      demandCount: r.demandCount,
      yoy:
        typeof rawYoy === 'number' && Number.isFinite(rawYoy)
          ? rawYoy
          : r.yoyReason || '不可计算',
      yoyReason: r.yoyReason,
      coreSkills: r.coreSkills,
    }
  }),
)

const uncomputable = computed(() => {
  if (!props.metric) return false
  const value: unknown = props.metric.value
  return value === null || value === undefined || typeof value !== 'number' || Number.isNaN(value)
})
</script>

<template>
  <section class="detail">
    <header class="head">
      <h3 class="title">岗位明细（MET-09）</h3>
      <span class="caliber">口径版本：{{ metric?.calculatorVersion || '未提供' }}</span>
    </header>

    <UncomputableHint v-if="uncomputable" :reason="metric?.reason" />

    <div v-if="error" class="state state--error">加载失败：{{ error }}</div>
    <DataTable
      v-else
      :columns="columns"
      :rows="tableRows"
      :loading="loading"
      empty-text="无符合条件数据"
      @sort-change="emit('sort-change', $event)"
      @export="emit('export')"
    />

    <p class="note">
      批量指标未返回岗位明细行（MET-09 的 trackBreakdown 结构未登记）；空表不造零值行。
      本表仅含上述五列，分级字段已按 D-23 移出。
    </p>
  </section>
</template>

<style scoped>
.detail {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-sm);
  padding: var(--ti-space-4);
}

.head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
  margin-bottom: var(--ti-space-3);
}

.title {
  margin: 0;
  font-size: var(--ti-font-md);
  font-weight: 600;
  color: var(--ti-color-text);
}

.caliber {
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-disabled);
}

.state {
  padding: var(--ti-space-6) var(--ti-space-3);
  text-align: center;
  border-radius: var(--ti-radius-sm);
  font-size: var(--ti-font-sm);
}

.state--error {
  color: var(--ti-color-danger-text);
  background: var(--ti-color-danger-bg);
}

.note {
  margin: var(--ti-space-3) 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}
</style>
