<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, watch } from 'vue'
import FilterBar from '@/components/FilterBar.vue'
import DataTable from '@/components/DataTable.vue'
import MetricCard from '@/components/MetricCard.vue'
import { getSummary } from '@/api/query'
import type { SummaryParams } from '@/api/query'
import { useAsync } from '@/composables/useAsync'
import { DEFAULT_RANGE_LABEL, useFilterStore } from '@/stores/filter'
import type { DimensionSummaryVO } from '@/types/api.generated'

/**
 * 6.4.2 查询分析：五维组合 + 岗位需求总数 + 岗位需求排行。
 *
 * <p><b>只保留两块（tasks 5.1.3 P-84，2026-12-04 用户裁决）。</b>分布图与省→市下钻
 * 本期不做、入口与卡片已移除：分布类端点后端从未提供（P-35），下钻依赖
 * `countByCity` 而分析视图未暴露城市列（`job_post.work_city` 不在授权对象内）。
 * 区域维度同样不做——筛选栏的区域下拉已一并去掉，留一个筛了不生效的下拉，
 * 比报错更难发现。后端两个方法仍抛 `UnsupportedOperationException`，作为缺口记录。
 *
 * <p><b>时间窗必选，默认已给、空态显式。</b>默认区间来自 `stores/filter.ts` 的
 * 「近 12 个自然月」（对齐 AC-13），首屏直接出数；起止被清空才停在提示态、不发请求。
 * 组合条件下无结果时显示「无符合条件数据」并回显区间，而不是把空列表渲染成一张全零表。
 *
 * <p><b>排行与总数会对不上，这是对的。</b>未归一（`std_position_id IS NULL`）的帖子
 * 计入总数、进不了排行（BI-04），所以「排行合计 &lt; 总数」。差额必须在页面上说明，
 * 否则看起来像算错——这一行不是装饰，是口径的一部分。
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
  // 区域维度本期不做（P-84）：字段保留只为兼容 FilterBar 的入参形状，恒为 null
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

const summary = useAsync<DimensionSummaryVO, SummaryParams>((signal, params) =>
  getSummary(params ?? {}, signal),
)
const summaryState = summary.state

function load(): void {
  if (!hasTimeRange.value) {
    summary.cancel()
    return
  }
  void summary.run({
    from: month(draft.startDate),
    to: month(draft.endDate),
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
})

const columns = [
  { key: 'positionName', label: '岗位名称' },
  { key: 'demandCount', label: '需求数' },
  { key: 'yoy', label: '同比' },
  { key: 'yoyReason', label: '同比原因' },
  { key: 'coreSkills', label: '核心技能' },
]

/** 同比不可计算时只在「同比」列标「不可计算」，具体原因归「同比原因」列，不重复两遍。 */
const rows = computed<Record<string, unknown>[]>(() =>
  (summary.state.value.data?.ranking ?? []).map((r) => {
    const rawYoy: unknown = r.yoy
    return {
      positionName: r.positionName,
      demandCount: r.demandCount,
      yoy:
        typeof rawYoy === 'number' && Number.isFinite(rawYoy)
          ? rawYoy
          : '不可计算',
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

/** 排行合计：需求数在 JSON 里是字符串（Long → String，避免前端精度丢失）。 */
const rankedTotal = computed(() =>
  rows.value.reduce((sum, row) => sum + Number(row.demandCount ?? 0), 0),
)

/**
 * 未计入排行的差额。总数含「未归一」与「所属标准岗位已停用」两类帖子，排行只含
 * 可归一的在用岗位，两者不相等是设计的结果（BI-04）；差额为 0 时不渲染，避免
 * 正确情形下也多一行噪音。
 */
const unrankedNote = computed(() => {
  const total = positionCount.value?.value
  if (typeof total !== 'number') {
    return ''
  }
  const gap = Math.round(total) - rankedTotal.value
  if (gap <= 0) {
    return ''
  }
  return `另有 ${gap} 条岗位未计入排行（未归一到标准岗位，或所属标准岗位已停用，仍计入总数）；排行合计 ${rankedTotal.value}。`
})
</script>

<template>
  <section class="analysis">
    <header class="head">
      <h2 class="title">查询分析</h2>
      <p class="subtitle">
        按{{ DEFAULT_RANGE_LABEL }}（{{ windowText }}）取数；可按企业、岗位、技能筛选，查看该条件下的岗位需求总数与需求排行。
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
        当前区间（{{ windowText }}）无符合条件数据，可调整筛选条件后重新查询。
      </p>

      <template v-else>
        <div class="summary">
          <MetricCard v-if="positionCount" title="岗位需求总数" :metric="positionCount" />
          <DataTable :columns="columns" :rows="rows" empty-text="无符合条件数据" />
        </div>
        <p v-if="unrankedNote" class="note">{{ unrankedNote }}</p>
      </template>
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

.note {
  margin: var(--ti-space-3) 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

@media (max-width: 900px) {
  .summary {
    grid-template-columns: 1fr;
  }
}
</style>
