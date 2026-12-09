<script setup lang="ts">
import { computed } from 'vue'
import DataTable from '@/components/DataTable.vue'
import type { DimensionSummaryVO_PositionVO, MetricVO } from '@/types/api.generated'

/**
 * MET-09 岗位明细表（tasks 6.3.9 / AC-52 / D-23 / spec v3.17）。
 *
 * <p><b>D-23：表头不得出现「紧缺指数」「紧缺状态」两列。</b>紧缺阈值分级已从
 * 领域层移出（tasks 3.4.10），前端不能凭空补回两列并填 0。
 *
 * <p><b>v3.17：展示「覆盖城市」而不是「同比」。</b>系统只有一期数据（库中 2026-01~12
 * 共 280 帖，去年同期 0 行），同比的分母恒为 0，`PositionDetailRanker` 只能按 BI-12
 * 返回「不可计算」——十行一样，等于一列废格。接口仍在返回 `yoy` / `yoyReason`
 * （口径没废），有跨年数据后把两列换回来即可。
 *
 * <p>「同比原因」列一并去掉：同比数值不再展示，留着它就成了「解释一个界面上不存在的值」
 * 的悬空列。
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
  { key: 'cities', label: '覆盖城市' },
  { key: 'coreSkills', label: '核心技能' },
]

/** 城市多于 3 个时收尾成「等 N 城」，不把一格撑成一行。 */
function cityText(cities: string[] | null | undefined): string {
  const list = (cities ?? []).filter((city) => city && city.trim().length > 0)
  if (list.length === 0) return '—'
  if (list.length <= 3) return list.join('、')
  return `${list.slice(0, 3).join('、')} 等 ${list.length} 城`
}

const tableRows = computed<Record<string, unknown>[]>(() =>
  (props.rows ?? []).map((r) => ({
    positionName: r.positionName,
    demandCount: r.demandCount,
    cities: cityText(r.cities),
    coreSkills: r.coreSkills,
  })),
)

/**
 * 空表就是空表，不是「不可计算」（v0.68 / tasks 6.2.10）。
 *
 * <p>原先这里在 `rows` 为空且 `metric.value` 为 null 时挂 `UncomputableHint`，
 * 而 MET-09 是列表类指标、`value` **恒为 null**，于是任何空表都会显示「当前口径下不可计算」，
 * 原因还是「列表类指标：走明细接口取」——那张表就是明细本身，这句话自相矛盾。
 *
 * <p>真机触发路径：筛选某企业后它的需求全部未归一（`std_position_id IS NULL`），
 * 排行 0 行，页面却报「不可计算」，看起来像系统算不出来。全库 34 家企业里 23 家如此，
 * 所以这条路径很容易撞上。成因（未归一 / 标准岗位已停用）由父组件的差额提示承担：
 * 「另有 N 条岗位未计入排行（未归一到标准岗位…仍计入总数）」。
 *
 * <p>`metric` 仍保留：表头右上角的「口径版本」要从它取。
 */

/**
 * 表下说明随有无数据切换。
 *
 * <p>原固定文案「批量指标未返回岗位明细行」描述的是**空表**的成因，有行时照样显示
 * 就成了「10 行数据下面说没有数据」。D-23 的「仅含五列、分级字段已移出」两句在两态都成立。
 */
const noteText = computed(() =>
  (props.rows?.length ?? 0) > 0
    ? '本表仅含上述四列，分级字段已按 D-23 移出；未归一岗位不进排行，差额见表格下方说明。'
    : '本表仅含上述四列，分级字段已按 D-23 移出；未纳入排行的岗位需求见上方总数与差额说明。',
)
</script>

<template>
  <section class="detail">
    <header class="head">
      <h3 class="title">岗位明细（MET-09）</h3>
      <span class="caliber">口径版本：{{ metric?.calculatorVersion || '未提供' }}</span>
    </header>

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

    <p class="note">{{ noteText }}</p>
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
