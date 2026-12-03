<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, watch } from 'vue'
import FilterBar from '@/components/FilterBar.vue'
import DataTable from '@/components/DataTable.vue'
import MetricCard from '@/components/MetricCard.vue'
import RegionDrilldown from '@/components/RegionDrilldown.vue'
import {
  DISTRIBUTIONS_UNAVAILABLE,
  getDistributions,
  getRegionDrilldown,
  getSummary,
} from '@/api/query'
import type { RegionDrilldownParams, SummaryParams } from '@/api/query'
import { useAsync } from '@/composables/useAsync'
import { DEFAULT_RANGE_LABEL, useFilterStore } from '@/stores/filter'
import type { DimensionSummaryVO, RegionDrilldownVO } from '@/types/api.generated'

/**
 * 6.4.2 查询分析：五维组合 + 汇总表 + 分布图 + 省→市下钻。
 *
 * <p><b>汇总与分布同源一次请求（BI-11）。</b>页面只对 `getSummary` 发一次请求，
 * 汇总表与分布区共用同一份响应，不各调一次接口；分布类取数端点后端根本没提供
 * （P-35），因此分布区只登记原因，不生成空数组，也不画一条全零分布图。
 *
 * <p><b>时间窗必选，默认已给、空态显式。</b>默认区间来自 `stores/filter.ts` 的
 * 「近 12 个自然月」（对齐 AC-13），首屏直接出数；起止被清空才停在提示态、不发请求。
 * 组合条件下无结果时显示「无符合条件数据」并回显区间，而不是把空列表渲染成一张全零表。
 *
 * <p><b>下钻不丢筛选。</b>`RegionDrilldown` 回抛的 `filters` 原样随 `getRegionDrilldown`
 * 下发；合计不等与后端 `warnings` 都在页面上显式可见。
 */
interface FilterDraft {
  startDate: string | null
  endDate: string | null
  regionCode: string | null
  topN: number
  enterpriseId?: string | null
  positionId?: string | null
  tagId?: string | null
}

const filter = useFilterStore()
const draft = reactive<FilterDraft>({
  startDate: filter.state.startDate,
  endDate: filter.state.endDate,
  regionCode: filter.state.regionCode,
  topN: filter.state.topN,
  enterpriseId: null,
  positionId: null,
  tagId: null,
})

const hasTimeRange = computed(() => Boolean(draft.startDate && draft.endDate))

/** 当前生效区间文案：空态与副标题都要说清「这一屏看的是哪段时间」。 */
const windowText = computed(() => `${draft.startDate ?? '—'} ~ ${draft.endDate ?? '—'}`)

function month(value: string | null): string | undefined {
  return value ? value.slice(0, 7) : undefined
}

/** 分布取数显式不可用：调用即抛原因，不返回空数组冒充「这段时间没有分布」。 */
const distributionsReason = (() => {
  try {
    getDistributions()
    return DISTRIBUTIONS_UNAVAILABLE
  } catch (err) {
    return err instanceof Error ? err.message : DISTRIBUTIONS_UNAVAILABLE
  }
})()

const summary = useAsync<DimensionSummaryVO, SummaryParams>((signal, params) =>
  getSummary(params ?? {}, signal),
)
const drill = useAsync<RegionDrilldownVO, RegionDrilldownParams>((signal, params) =>
  getRegionDrilldown(params ?? {}, signal),
)
const summaryState = summary.state
const drillState = drill.state

function load(): void {
  if (!hasTimeRange.value) {
    summary.cancel()
    return
  }
  void summary.run({
    from: month(draft.startDate),
    to: month(draft.endDate),
    region: draft.regionCode ?? undefined,
    enterpriseId: draft.enterpriseId ?? undefined,
    positionId: draft.positionId ?? undefined,
    tagId: draft.tagId ?? undefined,
    topN: draft.topN,
  })
}

function onFieldChange(next: FilterDraft): void {
  Object.assign(draft, {
    startDate: next.startDate ?? null,
    endDate: next.endDate ?? null,
    regionCode: next.regionCode ?? null,
    topN: next.topN,
    enterpriseId: next.enterpriseId ?? null,
    positionId: next.positionId ?? null,
    tagId: next.tagId ?? null,
  })
}

function onSubmit(next: FilterDraft): void {
  onFieldChange(next)
  void load()
}

watch(
  () => `${filter.state.startDate ?? ''}|${filter.state.endDate ?? ''}`,
  () => {
    if (draft.startDate === filter.state.startDate && draft.endDate === filter.state.endDate) return
    draft.startDate = filter.state.startDate
    draft.endDate = filter.state.endDate
    void load()
  },
)

onMounted(() => {
  void load()
})
onBeforeUnmount(() => {
  summary.cancel()
  drill.cancel()
})

const columns = [
  { key: 'positionName', label: '岗位名称' },
  { key: 'demandCount', label: '需求数' },
  { key: 'yoy', label: '同比' },
  { key: 'yoyReason', label: '同比原因' },
  { key: 'coreSkills', label: '核心技能' },
]

/** 同比不可计算时显示原因文案，不落 0。表头不含分级字段（D-23 已移出）。 */
const rows = computed<Record<string, unknown>[]>(() =>
  (summary.state.value.data?.ranking ?? []).map((r) => {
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

const positionCount = computed(() => summary.state.value.data?.positionCount ?? null)

const isEmpty = computed(() => {
  const s = summary.state.value
  return !s.loading && !s.error && s.data !== null && rows.value.length === 0
})

const currentFilters = computed<Record<string, string | null>>(() => ({
  from: month(draft.startDate) ?? null,
  to: month(draft.endDate) ?? null,
  region: draft.regionCode,
  enterpriseId: draft.enterpriseId,
  positionId: draft.positionId,
  tagId: draft.tagId,
}))

const filterText = computed(() => {
  const parts = Object.entries(currentFilters.value).filter(([, v]) => v !== null && v !== '')
  return parts.length ? parts.map(([k, v]) => `${k}=${v}`).join('、') : '未设置筛选条件'
})

const drillWarnings = computed(() => drill.state.value.data?.warnings ?? [])

function onDrill(payload: { region: string; filters: Record<string, string | null> }): void {
  const f = payload.filters
  void drill.run({
    region: payload.region || draft.regionCode || undefined,
    from: f.from ?? month(draft.startDate),
    to: f.to ?? month(draft.endDate),
    positionId: f.positionId ?? undefined,
    tagId: f.tagId ?? undefined,
  })
}
</script>

<template>
  <section class="analysis">
    <header class="head">
      <h2 class="title">查询分析</h2>
      <p class="subtitle">
        五维组合查询；默认按{{ DEFAULT_RANGE_LABEL }}（{{ windowText }}）取数，汇总表与分布区共用一次取数，省→市下钻携带当前筛选条件。
      </p>
    </header>

    <FilterBar :model-value="draft" @update:model-value="onFieldChange" @change="onSubmit" />

    <!-- 时间窗必选：未选时不发请求、不铺空表 -->
    <p v-if="!hasTimeRange" class="gate" role="status">
      <span class="gate-mark" aria-hidden="true">!</span>请先选择时间范围，再查询汇总数据。
    </p>

    <template v-else>
      <p v-if="summaryState.loading" class="state">正在加载…</p>
      <p v-else-if="summaryState.error" class="state state--error">
        加载失败：{{ summaryState.error }}
      </p>
      <p v-else-if="isEmpty" class="state" role="status">
        当前区间（{{ windowText }}）无符合条件数据，可调整时间范围后重新查询。
      </p>

      <template v-else>
        <div class="summary">
          <MetricCard v-if="positionCount" title="岗位需求总数" :metric="positionCount" />
          <DataTable :columns="columns" :rows="rows" empty-text="无符合条件数据" />
        </div>
      </template>

      <section class="block">
        <h3 class="block-title">分布图</h3>
        <div class="unavailable" role="status">
          <p class="unavailable-title">{{ distributionsReason }}</p>
          <p class="unavailable-note">
            后端未提供分布类取数端点；此处不生成空数组，也不画全零分布图冒充「没有分布数据」。
          </p>
        </div>
      </section>

      <RegionDrilldown
        :drilldown="drillState.data"
        :filters="currentFilters"
        :province="draft.regionCode"
        :loading="drillState.loading"
        :error="drillState.error"
        @drilldown="onDrill"
      />
      <p class="drill-note">下钻携带筛选条件：{{ filterText }}</p>
      <div v-if="drillWarnings.length" class="warnings" role="status">
        <p v-for="(w, i) in drillWarnings" :key="i">后端告警：{{ w }}</p>
      </div>
    </template>
  </section>
</template>

<style scoped>
.head {
  margin-bottom: var(--ti-space-4);
}

.title {
  font-size: var(--ti-font-xl);
}

.subtitle {
  margin: 2px 0 0;
  color: var(--ti-color-text-secondary);
  font-size: var(--ti-font-sm);
}

.gate {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  margin: var(--ti-space-4) 0 0;
  padding: var(--ti-space-3) var(--ti-space-4);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-warning-bg);
  color: var(--ti-color-warning-text);
  font-size: var(--ti-font-md);
}

.gate-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 18px;
  width: 18px;
  height: 18px;
  border-radius: 50%;
  background: var(--ti-color-bg-elevated);
  font-weight: 700;
}

.state {
  margin: var(--ti-space-4) 0 0;
  padding: var(--ti-space-6) var(--ti-space-3);
  text-align: center;
  border-radius: var(--ti-radius-sm);
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-elevated);
  font-size: var(--ti-font-sm);
}

.state--error {
  color: var(--ti-color-danger-text);
  background: var(--ti-color-danger-bg);
}

.summary {
  display: grid;
  grid-template-columns: minmax(220px, 1fr) minmax(0, 2fr);
  gap: var(--ti-space-4);
  margin-top: var(--ti-space-4);
  align-items: start;
}

.block {
  margin-top: var(--ti-space-4);
  padding: var(--ti-space-4);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
}

.block-title {
  margin: 0 0 var(--ti-space-3);
  font-size: var(--ti-font-md);
  font-weight: 600;
  color: var(--ti-color-text);
}

.unavailable {
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-warning-bg);
  color: var(--ti-color-warning-text);
}

.unavailable-title {
  margin: 0;
  font-size: var(--ti-font-md);
  font-weight: 600;
}

.unavailable-note {
  margin: var(--ti-space-1) 0 0;
  font-size: var(--ti-font-sm);
}

.analysis > :deep(.drill) {
  margin-top: var(--ti-space-4);
}

.drill-note {
  margin: var(--ti-space-3) 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.warnings {
  margin-top: var(--ti-space-3);
  padding: var(--ti-space-2) var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-warning-bg);
  color: var(--ti-color-warning-text);
  font-size: var(--ti-font-sm);
}

.warnings p {
  margin: 0;
}

@media (max-width: 900px) {
  .summary {
    grid-template-columns: 1fr;
  }
}
</style>
