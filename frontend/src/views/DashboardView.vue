<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch, type Component } from 'vue'
import {
  Briefcase,
  Collection,
  Cpu,
  Location,
  OfficeBuilding,
  Odometer,
  PieChart,
  Tickets,
  TrendCharts,
} from '@element-plus/icons-vue'
import { ElIcon } from 'element-plus'
import BaseChart from '@/components/BaseChart.vue'
import FilterBar from '@/components/FilterBar.vue'
import MetricCard from '@/components/MetricCard.vue'
import PositionDetailTable from '@/components/PositionDetailTable.vue'
import DataQualityCard from '@/components/DataQualityCard.vue'
import PositionCountChart from '@/components/charts/PositionCountChart.vue'
import SkillTagChart from '@/components/charts/SkillTagChart.vue'
import AiRatioCard from '@/components/charts/AiRatioCard.vue'
import EnterpriseTrendChart from '@/components/charts/EnterpriseTrendChart.vue'
import SkillHeatRank from '@/components/charts/SkillHeatRank.vue'
import RegionCompareChart from '@/components/charts/RegionCompareChart.vue'
import { batchMetrics, getRegionDrilldown, getTrends } from '@/api/metrics'
import type {
  BatchMetricParams,
  RegionDrilldownParams,
  TrendParams,
} from '@/api/metrics'
import { DISTRIBUTIONS_UNAVAILABLE, getFilterOptions, getSummary } from '@/api/query'
import type { FilterOptions, SummaryParams } from '@/api/query'
import { SCORE_UNAVAILABLE } from '@/api/governance'
import { useAsync } from '@/composables/useAsync'
import { DEFAULT_RANGE_LABEL, useFilterStore } from '@/stores/filter'
import type {
  BatchMetricVO,
  DimensionSummaryVO,
  MetricVO,
  RegionDrilldownVO,
  TrendVO,
} from '@/types/api.generated'

/**
 * 6.3.3 产业数据看板：首屏**一次** `metrics/batch` 取齐 9 项指标，再按指标铺卡片与图表区。
 *
 * <p><b>指标只发一次批量，趋势序列单独一条。</b>`batchMetrics` 是单次调用封装
 * （见 api/metrics.ts），9 项指标一次送出，页面绝不循环调单项接口，也不用 `Promise.all`
 * 把 N 次逐条请求伪装成「一次批量」——那样同屏数字会来自不同取数时点。
 * 趋势折线是逐点序列（`/analysis/trends`），与指标不是同一份资源，首屏单独取一次；
 * 区域下钻、明细汇总仍只在用户交互时发起。
 *
 * <p><b>版面按「能算 / 不能算」两分，而不是九宫格平铺。</b>取数通道接通后（v5.04，`V16`
 * 的三张视图）能算的是 6 项（MET-01/02/03/04/08/10），MET-09 是列表类走明细表，
 * 真正算不出的只剩 MET-06（OI-10 口径未定）与 MET-07（OI-11 权重未定）。
 *
 * <p><b>算不出的那两项不再展示（v5.06）。</b>原来它们连同「另有 2 项能力缺少后端端点」
 * 折进一条「N 项暂不可计算」，展开是几段开发者话术（表名、tasks 编号）。业务首屏要的是数值，
 * 没有数值的项与该缺口的登记都不该占版面——由 `PENDING_SECTION_ENABLED` 一处开关同时关掉
 * 折叠区与首部计数（**两处必须同开关**，否则顶部写「2 项暂不可计算」而下方没有清单）。
 *
 * <p><b>摘的是呈现，不是「把不可计算显示成 0」。</b>页面上既没有 0、也没有任何伪造数值，
 * 被摘的项只是不出现；缺口仍可从接口 `reason` 与 `tasks.md` 5.1.3 / P-27 / P-35 逐项查到。
 * BI-12 禁的是伪装，不是「必须在看板上列出」（边界见 spec v3.16 ②）。
 *
 * <p><b>「算不出」与「见明细表」不能按 reason 文本区分。</b>MET-07 与 MET-09 的 reason
 * 原本一字不差（都是「列表类指标：走明细接口取」），但 MET-07 的热度榜没有任何入口，
 * 把它当成「见明细表」就是在指一个不存在的去处，故按编码认定（`LIST_METRIC_CODES`）。
 *
 * <p><b>技术诊断不出现在默认视图。</b>后端把 `UnsupportedOperationException` 的原文
 * （含表名、视图名、tasks 编号）当 `reason` 下发，直接铺在卡片上对业务用户毫无意义。
 * 恢复展示后，默认仍只给人话（`plainReason`），原文收进每条下面的「技术细节」。
 *
 * <p><b>空态不铺卡。</b>`metrics: {}` 是「无符合条件数据」，不铺 9 张空卡；
 * `value=null` 不回落成 0；质量评分（P-27）与分布取数（P-35）后端根本没有端点，
 * 在展示口径恢复前也不在页面上写「缺端点」——它们只在文档里登记。
 */
const METRIC_CODES = [
  'MET-01',
  'MET-02',
  'MET-03',
  'MET-04',
  'MET-06',
  'MET-07',
  'MET-08',
  'MET-09',
  'MET-10',
] as const

/**
 * 卡片标题只用中文名：指标码不落到页面上，避免删掉的编码以文案形式回来。
 */
const METRIC_TITLES: Record<string, string> = {
  'MET-01': '岗位需求总数',
  'MET-02': '技能标签需求',
  'MET-03': 'AI 相关岗位占比',
  'MET-04': '季度新增企业数',
  'MET-06': '企业需求趋势',
  'MET-07': '技能热度',
  'MET-08': '区域需求对比',
  'MET-09': '岗位明细',
  'MET-10': '数据质量',
}

/**
 * 指标图标：只帮扫读时「认出这是哪类指标」（岗位 / 技能 / AI / 企业 / 区域 / 质量），
 * 不承载任何数据语义；没进表的指标卡自然退回纯文字标题。
 */
const METRIC_ICONS: Record<string, Component> = {
  'MET-01': Briefcase,
  'MET-02': Collection,
  'MET-03': Cpu,
  'MET-04': OfficeBuilding,
  'MET-08': Location,
  'MET-10': Odometer,
}

/**
 * 单位与小数位：不写单位是「252.00」这类数字让人读不懂的主因。
 * 计数类取整（岗位数没有 0.5 个），占比保留 1 位（7.5% 比 7.50% 好读）。
 */
const METRIC_DISPLAY: Record<string, { unit: string; precision: number }> = {
  'MET-01': { unit: ' 个', precision: 0 },
  'MET-02': { unit: ' 条', precision: 0 },
  'MET-03': { unit: '%', precision: 1 },
  // v5.04：三项接上取数通道后进入主带，没有单位会让「1284」这类数字读不出量纲
  'MET-04': { unit: ' 家', precision: 0 },
  'MET-08': { unit: ' 个', precision: 0 },
  'MET-10': { unit: '%', precision: 1 },
}

/**
 * 列表类指标里**数值就在本页明细表**的那一个（MET-09 岗位明细）。
 *
 * <p><b>只能按编码认，不能按「reason 里有没有『列表类』」认。</b>MET-07 技能热度也是列表类、
 * `batch` 也回同一句「走明细接口取」，但它的热度榜至今没有任何入口（`loadSkillMetrics`
 * 仍因薪资列未接入而抛错、三项权重 OI-11 未定），把它一并挪进「见明细表」是在编一个
 * 不存在的去处。它属于「算不出」，v5.06 起随 `PENDING_SECTION_ENABLED` 一并从页面隐去
 * （此前登记在折叠清单里），不再按「见明细表」展示。
 */
const LIST_METRIC_CODES = new Set(['MET-09'])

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

/** 页面内五维草稿：初始化自跨页 store，之后由 FilterBar 的提交更新。 */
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

const metrics = useAsync<BatchMetricVO, BatchMetricParams>((signal, params) =>
  batchMetrics(params ?? {}, signal),
)
const trends = useAsync<TrendVO, TrendParams>((signal, params) => getTrends(params ?? {}, signal))
const drill = useAsync<RegionDrilldownVO, RegionDrilldownParams>((signal, params) =>
  getRegionDrilldown(params ?? {}, signal),
)
const summary = useAsync<DimensionSummaryVO, SummaryParams>((signal, params) =>
  getSummary(params ?? {}, signal),
)

/**
 * 筛选栏的三组下拉（tasks 6.2.8；plan v0.67）。
 *
 * <p><b>独立一个 `useAsync`，不并进 `load()`</b>：它回答「系统里有哪些岗位 / 技能 / 企业」，
 * 与时间窗无关，首屏取一次即可；并进 `load()` 会让每次点「查询」都重取一遍选项，
 * 而选项集合并没有变。更重要的是失败隔离——选项取不到只该让三个下拉退化为「不限」，
 * 不能把整页指标与明细一起打进错误态。
 *
 * <p>**没有选项时下拉只剩「不限」，这正是用户报的那个现象**：`FilterBar` 一直有
 * `enterpriseOptions` / `positionOptions` / `tagOptions` 三个 prop，此前没有任何地方传值。
 */
const filterOptions = useAsync<FilterOptions>((signal) => getFilterOptions(signal))

/** 三组选项映射成 `FilterBar` 的 `{value, label}`；`value` 保持字符串，与筛选态同型。 */
const enterpriseOptions = computed(() =>
  (filterOptions.state.value.data?.enterprises ?? []).map((item) => ({
    value: item.enterpriseId,
    label: item.enterpriseName,
  })),
)
const positionOptions = computed(() =>
  (filterOptions.state.value.data?.positions ?? []).map((item) => ({
    value: item.id,
    label: item.name,
  })),
)
const tagOptions = computed(() =>
  (filterOptions.state.value.data?.tags ?? []).map((item) => ({
    value: item.id,
    label: item.name,
  })),
)
/** 非空即企业下拉不可用（教师只到聚合）；原因由后端给，前端不自己编。 */
const enterpriseHint = computed(() => filterOptions.state.value.data?.enterpriseReason ?? null)

// 模板里用顶层 ref 自动解包，避免写一串 .state.value
const metricsState = metrics.state
const trendsState = trends.state
const drillState = drill.state
const summaryState = summary.state

/** 首屏取数入口：`batch` 取 9 项指标（一次，不逐项往返），`trends` 取趋势序列（另一个资源）。 */
function load(): void {
  if (!hasTimeRange.value) {
    metrics.cancel()
    trends.cancel()
    summary.cancel()
    return
  }
  const params: BatchMetricParams = {
    metricCodes: METRIC_CODES.join(','),
    from: month(draft.startDate),
    to: month(draft.endDate),
  }
  if (draft.regionCode) params.region = draft.regionCode
  // 企业 / 技能与岗位一样下传（plan v0.68）：只传岗位会让「选了企业、六张卡不动」，
  // 而界面上看起来是筛过的。MET-04 / MET-10 两项全库口径指标由后端判「带维度算不出」，
  // 回来的是 null + 原因，卡片照 BI-12 显示原因而不是沿用全库数字。
  if (draft.enterpriseId) params.enterpriseId = draft.enterpriseId
  if (draft.positionId) params.positionId = draft.positionId
  if (draft.tagId) params.tagId = draft.tagId
  void metrics.run(params)
  void trends.run(trendParams())
  // 明细区（MET-09）与核心指标同一次「查询」取数：v4.65 的「数据常驻」口径，
  // 不再等用户点技能下钻才发请求。合并查询分析页后这里是它唯一的落脚点。
  void summary.run(summaryParams())
}

/**
 * 明细与差额共用这一次请求：差额 = 总数 − 排行合计，两者必须同源，
 * 否则并发刷新时会出现「差额为负」的假告警（BI-11 同一指标口径唯一）。
 */
function summaryParams(): SummaryParams {
  return {
    from: month(draft.startDate),
    to: month(draft.endDate),
    region: draft.regionCode ?? undefined,
    enterpriseId: draft.enterpriseId ?? undefined,
    positionId: draft.positionId ?? undefined,
    tagId: draft.tagId ?? undefined,
    topN: draft.topN,
  }
}

/**
 * 趋势序列的取数与指标分开：指标用 batch 一次取齐，趋势是逐点序列、本来就要单独请求。
 * 两者共用同一组筛选条件，否则折线求和与 MET-01 汇总对不上（AC-56）。
 */
function trendParams(): TrendParams {
  return {
    granularity: granularity.value,
    from: month(draft.startDate),
    to: month(draft.endDate),
    region: draft.regionCode ?? undefined,
    positionId: draft.positionId ?? undefined,
    tagId: draft.tagId ?? undefined,
  }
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

/** 点「查询」才重新取数；只改下拉不发请求，与 FilterBar 的 change 语义一致。 */
function onSubmit(next: FilterDraft): void {
  onFieldChange(next)
  void load()
}

// 顶栏时间窗与看板联动：外部（布局）改了 store 时重新取一次，非 immediate 不与首屏叠加
watch(
  () => `${filter.state.startDate ?? ''}|${filter.state.endDate ?? ''}`,
  () => {
    if (draft.startDate === filter.state.startDate && draft.endDate === filter.state.endDate) {
      return
    }
    draft.startDate = filter.state.startDate
    draft.endDate = filter.state.endDate
    void load()
  },
)

onMounted(() => {
  // 选项与指标互不等待：选项慢或失败时指标照常出数，反之亦然
  void filterOptions.run()
  void load()
})
onBeforeUnmount(() => {
  metrics.cancel()
  trends.cancel()
  drill.cancel()
  summary.cancel()
  filterOptions.cancel()
})

/**
 * 可计算判定必须按运行时事实：生成类型把 `value` 声明为 number，
 * 后端在算不出来时实际下发 null（`MetricCard` 里也做了同样的二次判定）。
 */
function isComputable(metric: MetricVO | null | undefined): boolean {
  const value: unknown = metric?.value
  return typeof value === 'number' && Number.isFinite(value)
}

const allCards = computed(() => {
  const data = metrics.state.value.data
  if (!data) return []
  return METRIC_CODES.filter((code) => data.metrics?.[code]).map((code) => ({
    code,
    title: METRIC_TITLES[code],
    metric: data.metrics[code],
    icon: METRIC_ICONS[code],
  }))
})

/** 有数值的进主带，没数值的进折叠区——分组按 value 判定，不按指标码写死。 */
const kpiCards = computed(() => allCards.value.filter((card) => isComputable(card.metric)))

function isListMetric(metric: MetricVO | null | undefined, code: string): boolean {
  return !isComputable(metric) && LIST_METRIC_CODES.has(code)
}

/** 列表类指标（MET-09）：数值在明细表里，单独一行说明。 */
const listMetricCards = computed(() =>
  allCards.value.filter((card) => isListMetric(card.metric, card.code)),
)

/**
 * 「N 项指标暂不可计算」折叠区（含块尾「另有 2 项能力缺少后端端点」）：**整块不展示**（v5.06）。
 *
 * <p><b>摘的理由</b>：这块的全部内容是「数据源尚未接通」「后端未提供质量评分端点（P-27）」
 * 「后端未提供分布端点（P-35）」几段开发者话术——业务用户看首屏要的是数值，缺口台账属于
 * 交付文档与接口 `reason`，不该占版面（裁决与代价见 spec v3.16 的「界面入口（v3.16 登记）」）。
 *
 * <p><b>一处开关管两处</b>：首部「另有 N 项暂不可计算」计数与 `<details class="pending">` 同受
 * 本常量控制。只关折叠区会把「顶部说有 2 项、下面查不到清单」留在页面上——那正是 v5.05 修过的
 * 「指路是死的」形态。
 *
 * <p><b>保留全部可恢复件</b>：模板、样式、`plainReason` 人话映射、每条下的「技术细节」折叠、
 * `[data-metric]` 覆盖用例与 `PLAIN_REASONS` 都未删；改回 `true` 即恢复，无需改别的。
 *
 * <p><b>恢复前置</b>（不是开关本身能解决的）：MET-06 需 OI-10「有效职位」口径 +
 * `std_position.category` 列；MET-07 需 OI-11 三项权重 + 薪资列；P-27 / P-35 需真实端点。
 * 只翻开关＝把同一批开发者话术搬回来。
 */
const PENDING_SECTION_ENABLED: boolean = false

/** 算不出的那部分（当前不展示，保留计算以便开关恢复与用例断言）。 */
const pendingCards = computed(() =>
  allCards.value.filter((card) => !isComputable(card.metric) && !isListMetric(card.metric, card.code)),
)

/** 空态：后端返回了对象但一项指标都没有，不是「9 项都是 0」。 */
const isEmpty = computed(() => {
  const s = metrics.state.value
  return !s.loading && !s.error && s.data !== null && Object.keys(s.data.metrics ?? {}).length === 0
})

function metricOf(code: string): MetricVO | null {
  return metrics.state.value.data?.metrics?.[code] ?? null
}

function computable(code: string): boolean {
  return isComputable(metricOf(code))
}

function displayOf(code: string): { unit: string; precision: number } {
  return METRIC_DISPLAY[code] ?? { unit: '', precision: 0 }
}

/**
 * 图表按「手上真有没有可画的数据」决定渲染，而不是按指标能不能算。
 * 指标算得出但画不出（趋势无点、占比无目标值、共现端点缺失）时，留一个 260px 的空图框
 * 只会让人以为页面坏了——这类图不出现在主版面，原因统一进下方登记。
 */
const trendPoints = computed(() => trends.state.value.data?.points ?? [])
const showTrendChart = computed(() => computable('MET-01') && trendPoints.value.length > 0)

/** 占比对照图要有「目标值」才能画两根柱；只有当期值时，数值已在 KPI 卡里，无需重复一张图。 */
const showAiRatioChart = computed(() => {
  const target = metricOf('MET-03')?.targetRate
  return computable('MET-03') && typeof target === 'number' && Number.isFinite(target) && target > 0
})

/**
 * 技能共现端点需要 tagId，而看板没有「标签清单」入口可让用户选，故当前恒为 null。
 * 置空而不是画空柱：空柱会被读成「这些标签需求为 0」。
 */
const skillCooccurrence = computed(() => null)

const showSkillChart = computed(() => computable('MET-02') && skillCooccurrence.value !== null)

/**
 * MET-04 / MET-06 企业需求趋势：**当前没有序列来源，故不渲染**。
 *
 * <p>两处断点都在「取数」而不是「画图」：① `EnterpriseTrendChart` 的 `option` 要求
 * `props.trend`，而本页只传 `:metric` / `:metric-code`，全页也没有第二个 `getTrends`
 * 调用为它取数（唯一那次给了 MET-01 折线）；② 后端 `/analysis/trends` 的
 * `TREND_METRIC_CODE` 是 `MET_01` 常量、接口连 metric 入参都没有，MET-06 另缺
 * OI-10「有效职位」口径与 `std_position.category` 列（`countIndustryMonth` 仍抛
 * unsupported）。把 MET-01 的序列硬接过来会画出一条挂错标题的折线，比空态更糟。
 *
 * <p><b>恢复条件</b>：趋势端点支持 metric 维（或新增企业趋势端点）→ 把开关改回 `true`
 * **并同步传入 `:trend`**；MET-06 另需 OI-10 裁决。只翻开关＝换一种空卡。
 * 组件、模板、样式与 `CHART_COMPONENTS` 的四态用例一律保留。
 */
const ENTERPRISE_TREND_CHART_ENABLED = false

/**
 * MET-08 区域需求对比：**两个层级都拿不到数据源，故不渲染**。
 *
 * <p>省级要求 `props.drilldown`，而 `drilldown` 只在点过「市级」后才发请求；市级要带
 * `region`，可 `filter.state.regionCode` 恒为 `null`（区域筛选已按 P-84 裁撤，
 * `FilterBar` 的字段只为兼容既有调用方而留），于是每次点击都必然撞上
 * `RegionDrilldownService` 的「必须指定省份」→ 40001，把一句开发者话术刷在业务界面上。
 *
 * <p><b>恢复条件</b>：新增汇总级城市分布端点（`region` 可选）**或**恢复区域筛选，
 * 选中省份后才放开市级；把开关改回 `true` 并同步传 `:drilldown` / `:province`。
 */
const REGION_COMPARE_CHART_ENABLED = false

const showEnterpriseChart = computed(
  () => ENTERPRISE_TREND_CHART_ENABLED && computable('MET-04'),
)
const showHeatChart = computed(() => computable('MET-07'))
const showRegionChart = computed(() => REGION_COMPARE_CHART_ENABLED && computable('MET-08'))

/**
 * 明细区按「明细数据源是否真取到」判断，**不能**按 MET-09 的 value 是否可计算。
 *
 * <p>MET-09 是**列表类指标**：后端恒返回 `value=null` + reason「列表类指标：走明细接口取」，
 * 数值只在 `summary.ranking` 里。用 `computable('MET-09')` 当开关，等于**永久隐藏这张表**
 * ——v4.80 把查询分析页并进来时才暴露这一点：原查询页是独立渲染的，所以缺陷一直被遮住
 * （单测也一直绿，因为用例只断言「明细区不出现」而没断言「明细能出现」）。
 *
 * <p>空结果仍要渲染：表头 + 「无符合条件数据」是 AC-17 要求的显式空态，
 * 只有「一次都没取过」（`data` 为 null/undefined 且非加载中）才整块不出。
 */
const showSummaryTable = computed(() => {
  const s = summary.state.value
  return s.loading || Boolean(s.error) || s.data != null
})

/**
 * 数据质量卡（MET-10 明细卡）已按用户裁决（2026-12-07）从看板摘除——与质量台账页
 * （`/governance/issues`，`meta.inMenu: false`）是同一个裁决、同一组原因：
 * 卡片能显示的只有「后端未提供质量评分端点（P-27）」这句开发者话术，
 * 三要素下钻指向的 `dq_issue` 恒为 0 行，空表会被读成「数据很干净」（BI-12 同类错误）。
 *
 * <p><b>摘的是卡片，不是指标。</b>MET-10 仍是 `METRIC_CODES` 的九项之一、仍随 `batch` 取数；
 * 但**别把它写成「数值仍在指标卡上」**：真机 2026-12-07 实测该指标是 `value=null`，
 * reason 指向 tasks 5.1.3 的授权缺口（`ti_analysis` 读不到 `imp_task`/`imp_row_result`），
 * 当时落在「N 项暂不可计算」的折叠清单里——该清单已于 v5.06 整块隐去，故现在看板上
 * 连「数据质量不可计算」这句话也看不到。摘掉卡片后，看板上确实不再有「数据质量」的
 * 数值呈现——这是**既有缺口的可见化**，不是本次裁撤造成的（卡片本来也只显示 P-27 告警）。
 * 组件 `DataQualityCard.vue`、`api/governance.ts` 与 `/governance/dq-issues` 全部保留。
 *
 * <p><b>恢复方式</b>：把本常量改回 `true` 即可，无需改模板与样式（标题会跟着切回
 * 「岗位明细与数据质量」）。前置条件见 `tasks.md` P-96：补 `GET /governance/score`
 * （默认取最近一次成功导入的任务）+ 导入终态后调一次 `detect(postIds)`。
 */
const QUALITY_CARD_ENABLED: boolean = false
const showQualityCard = computed(() => QUALITY_CARD_ENABLED && computable('MET-10'))
const showDetails = computed(() => showSummaryTable.value || showQualityCard.value)

const hasAnyChart = computed(
  () =>
    showTrendChart.value ||
    showSkillChart.value ||
    showAiRatioChart.value ||
    showEnterpriseChart.value ||
    showHeatChart.value ||
    showRegionChart.value,
)

/**
 * 原因码翻成人话。后端原文形如「MET-04 不可计算：企业主体数取数尚未接入（tasks 5.1.3 缺口）：
 * 需要 ent_enterprise …」，含表名与任务号，不能直接给业务用户看。
 * 规则按包含匹配，覆盖不到就统一说「见技术细节」——不臆造原因，也不留白。
 */
const PLAIN_REASONS: [RegExp, string][] = [
  [/未接入|尚未接入|未获授权|未授权/, '数据源尚未接通，本期没有可用数值'],
  [/列表类|排行类/, '列表或排行类指标，数值在下方明细表里'],
  [/无已判定样本|未判定/, '当期没有已判定样本，占比缺少分母'],
  [/基数为\s*0|分母为零/, '基期或分母为零，比率与同比、环比无法计算'],
  [/无数据|无符合条件/, '当前区间没有可用于计算的数据'],
  [/权重未配置|未确认/, '评分权重尚未确认，综合分无法合成'],
]

function plainReason(reason?: string | null): string {
  const raw = reason?.trim()
  if (!raw) return '暂不可计算，原因未登记'
  const hit = PLAIN_REASONS.find(([pattern]) => pattern.test(raw))
  return hit ? hit[1] : '暂不可计算，具体原因见技术细节'
}

const summaryRows = computed(() => summary.state.value.data?.ranking ?? null)

/* ---- 岗位结构透视（2026-12-09 用户裁决：看板要更丰富的图表）----
 *
 * 四张图全部由 `summary.ranking` 派生——**与下方明细表同一次请求、同一份数据**，
 * 不发新请求，也不引入任何接口没给的维度（区域下钻 / 技能热度仍按既有缺口口径缺席）。
 * demandCount 在 JSON 里是字符串，必须 Number() 后再排序聚合。
 */
const structureRows = computed(() =>
  (summaryRows.value ?? [])
    .map((row) => ({ name: row.positionName, count: Number(row.demandCount ?? 0) }))
    .filter((row) => row.name && Number.isFinite(row.count) && row.count > 0)
    .sort((a, b) => b.count - a.count),
)

const showStructureCharts = computed(() => structureRows.value.length > 0)

/** 读取主题色：图表配色跟 CSS 变量走，换肤不用改代码（与 SkillHeatRank 同法）。 */
function chartPalette(): string[] {
  if (typeof document === 'undefined') return []
  const root = document.documentElement
  const read = (name: string) => getComputedStyle(root).getPropertyValue(name).trim()
  return [
    read('--ti-color-primary'),
    read('--ti-color-success'),
    read('--ti-color-warning'),
    read('--ti-color-danger'),
    read('--ti-color-info'),
  ]
}

/** 岗位需求排行 Top 10：横向条形，最高在最上（category 轴自下而上渲染，故反序）。 */
const rankOption = computed(() => {
  if (!showStructureCharts.value) return null
  const top = structureRows.value.slice(0, 10)
  return {
    color: chartPalette()[0],
    tooltip: { trigger: 'axis' },
    grid: { left: 112, right: 28, top: 12, bottom: 24 },
    xAxis: { type: 'value', minInterval: 1 },
    yAxis: { type: 'category', data: top.map((r) => r.name).reverse(), axisLabel: { width: 96, overflow: 'truncate' } },
    series: [{ name: '需求数', type: 'bar', data: top.map((r) => r.count).reverse(), barMaxWidth: 14 }],
  }
})

/** 岗位需求占比：Top 8 + 「其他」合并，避免小份额把扇区切成纸条。 */
const shareOption = computed(() => {
  if (!showStructureCharts.value) return null
  const rows = structureRows.value
  const top = rows.slice(0, 8)
  const restCount = rows.slice(8).reduce((sum, r) => sum + r.count, 0)
  const data = top.map((r) => ({ name: r.name, value: r.count }))
  if (restCount > 0) data.push({ name: '其他岗位', value: restCount })
  return {
    color: chartPalette(),
    tooltip: { trigger: 'item', formatter: '{b}：{c} 条（{d}%）' },
    legend: { bottom: 0, type: 'scroll', iconSize: 8 },
    series: [
      {
        name: '岗位需求占比',
        type: 'pie',
        radius: ['42%', '68%'],
        center: ['50%', '44%'],
        avoidLabelOverlap: true,
        itemStyle: { borderRadius: 3, borderColor: 'transparent', borderWidth: 1 },
        label: { formatter: '{d}%' },
        data,
      },
    ],
  }
})

/** 通用频次聚合：skill/cities 都按「明细行里出现过」计，不除重不外推。 */
function frequencyTop(field: 'cities' | 'coreSkills', limit = 10): { name: string; count: number }[] {
  const counter = new Map<string, number>()
  for (const row of summaryRows.value ?? []) {
    const values = field === 'cities' ? row.cities : row.coreSkills
    for (const value of values ?? []) {
      const name = (value ?? '').trim()
      if (!name) continue
      counter.set(name, (counter.get(name) ?? 0) + 1)
    }
  }
  return [...counter.entries()]
    .map(([name, count]) => ({ name, count }))
    .sort((a, b) => b.count - a.count)
    .slice(0, limit)
}

/** 覆盖城市 Top 10：数值是「涉及岗位数」，不是岗位需求条数——口径写在标题上。 */
const cityOption = computed(() => {
  const top = frequencyTop('cities')
  if (top.length === 0) return null
  return {
    color: chartPalette()[1],
    tooltip: { trigger: 'axis' },
    grid: { left: 88, right: 28, top: 12, bottom: 24 },
    xAxis: { type: 'value', minInterval: 1 },
    yAxis: { type: 'category', data: top.map((r) => r.name).reverse(), axisLabel: { width: 72, overflow: 'truncate' } },
    series: [{ name: '涉及岗位数', type: 'bar', data: top.map((r) => r.count).reverse(), barMaxWidth: 14 }],
  }
})

/** 核心技能 Top 10：同样是「涉及岗位数」，出现即计一次。 */
const skillOption = computed(() => {
  const top = frequencyTop('coreSkills')
  if (top.length === 0) return null
  return {
    color: chartPalette()[2],
    tooltip: { trigger: 'axis' },
    grid: { left: 104, right: 28, top: 12, bottom: 24 },
    xAxis: { type: 'value', minInterval: 1 },
    yAxis: { type: 'category', data: top.map((r) => r.name).reverse(), axisLabel: { width: 88, overflow: 'truncate' } },
    series: [{ name: '涉及岗位数', type: 'bar', data: top.map((r) => r.count).reverse(), barMaxWidth: 14 }],
  }
})

/**
 * 排行合计。`demandCount` 在 JSON 里是字符串（后端 Long → String，避免前端精度丢失），
 * 必须 `Number()` 后再求和，否则 `+` 会做字符串拼接。
 */
const summaryRankedTotal = computed(() =>
  (summaryRows.value ?? []).reduce((sum, row) => sum + Number(row.demandCount ?? 0), 0),
)

/**
 * 未计入排行的差额（BI-04、P-84 第④条）。
 *
 * <p>总数含「未归一」与「所属标准岗位已停用」两类帖子，排行只含可归一的在用岗位，
 * 两者不相等是**设计的结果**：252 条中 110 条 `std_position_id IS NULL`。这句话原本
 * 在已删除的查询分析页上，随页面一起消失就等于「一个数看起来算错了却没人解释」，
 * 故 v4.80 迁到看板明细区。差额为 0 时不渲染，避免正确情形下多一行噪音。
 *
 * <p>总数取 `summary` 自己的 `positionCount`，与 `ranking` 同出自同一次请求——
 * 若拿 `metrics/batch` 的 MET-01 来减，两次请求之间刷新会出现「差额为负」的假告警。
 */
const unrankedNote = computed(() => {
  const total: unknown = summary.state.value.data?.positionCount?.value
  if (typeof total !== 'number' || !Number.isFinite(total)) return ''
  const gap = Math.round(total) - summaryRankedTotal.value
  if (gap <= 0) return ''
  return `另有 ${gap} 条岗位未计入排行（未归一到标准岗位，或所属标准岗位已停用，仍计入总数）；排行合计 ${summaryRankedTotal.value}。`
})

const summaryError = computed(
  () => summary.state.value.error ?? metrics.state.value.error ?? null,
)

/** 下钻条件随请求整体回传，不能只带 tagId 让结果退回全量时间 / 全区域。 */
const currentFilters = computed<Record<string, string | null>>(() => ({
  from: month(draft.startDate) ?? null,
  to: month(draft.endDate) ?? null,
  region: draft.regionCode,
  positionId: draft.positionId,
  tagId: draft.tagId,
}))

const filterText = computed(() => {
  const parts = Object.entries(currentFilters.value).filter(([, v]) => v !== null && v !== '')
  return parts.length ? parts.map(([k, v]) => `${k}=${v}`).join('、') : '未设置筛选条件'
})

const granularity = ref<'quarter' | 'year'>('quarter')
const enterpriseCode = ref<'MET-04' | 'MET-06'>('MET-04')
const regionLevel = ref<'province' | 'city'>('province')
const lastDrillTag = ref<string | null>(null)
const drillWarnings = computed(() => drill.state.value.data?.warnings ?? [])

function onGranularity(value: 'quarter' | 'year'): void {
  granularity.value = value
  void trends.run(trendParams())
}

function onTagDrilldown(payload: { tagId: string; filters: Record<string, string | null> }): void {
  lastDrillTag.value = payload.tagId
  const f = payload.filters
  void summary.run({
    from: f.from ?? undefined,
    to: f.to ?? undefined,
    region: f.region ?? undefined,
    positionId: f.positionId ?? undefined,
    tagId: payload.tagId,
    topN: draft.topN,
  })
}

function onRegionLevel(value: 'province' | 'city'): void {
  regionLevel.value = value
  if (value !== 'city' || !hasTimeRange.value) return
  void drill.run({
    region: draft.regionCode ?? undefined,
    positionId: draft.positionId ?? undefined,
    tagId: draft.tagId ?? undefined,
    from: month(draft.startDate),
    to: month(draft.endDate),
  })
}
</script>

<template>
  <section class="dashboard">
    <header class="head">
      <div class="head-main">
        <h2 class="title">产业数据看板</h2>
        <p class="subtitle">
          {{ DEFAULT_RANGE_LABEL }}（{{ windowText }}）自动取数，一次批量、同一取数时点。
        </p>
      </div>
      <p v-if="metricsState.data" class="coverage">
        <span class="coverage-ok">{{ kpiCards.length }} 项可计算</span>
        <span v-if="PENDING_SECTION_ENABLED && pendingCards.length" class="coverage-pending">
          另有 {{ pendingCards.length }} 项暂不可计算
        </span>
      </p>
    </header>

    <FilterBar
      :model-value="draft"
      :enterprise-options="enterpriseOptions"
      :position-options="positionOptions"
      :tag-options="tagOptions"
      :enterprise-hint="enterpriseHint"
      @update:model-value="onFieldChange"
      @change="onSubmit"
    />

    <!-- 时间窗必选：停在提示态，连一次批量都不发 -->
    <p v-if="!hasTimeRange" class="gate" role="status">
      <span class="gate-mark" aria-hidden="true">!</span>请先选择时间范围，再查询指标。
    </p>

    <template v-else>
      <p v-if="metricsState.loading" class="state">正在加载…</p>
      <p v-else-if="metricsState.error" class="state state--error">
        加载失败：{{ metricsState.error }}
      </p>
      <p v-else-if="isEmpty" class="state" role="status">
        当前区间（{{ windowText }}）无符合条件数据，可调整时间范围后重新查询。
      </p>

      <template v-else>
        <!-- 主带：只有算得出来的指标。算不出来的不进这里，避免空卡与真数值同权 -->
        <section class="band">
          <h3 class="band-title">
            <el-icon class="band-icon" aria-hidden="true"><Odometer /></el-icon>核心指标
          </h3>
          <div v-if="kpiCards.length" class="kpi">
            <article
              v-for="card in kpiCards"
              :key="card.code"
              :data-metric="card.code"
              class="card"
            >
              <MetricCard
                :title="card.title"
                :metric="card.metric"
                :unit="displayOf(card.code).unit"
                :precision="displayOf(card.code).precision"
                :icon="card.icon"
              />
            </article>
          </div>
          <p v-else class="state" role="status">
            当前区间内没有可计算的指标。
          </p>
        </section>

        <!-- 图表只在真有数据时占版面：空图框不是信息，是噪音 -->
        <section v-if="hasAnyChart" class="band">
          <h3 class="band-title">
            <el-icon class="band-icon" aria-hidden="true"><TrendCharts /></el-icon>趋势与分布
          </h3>
          <div class="charts">
            <PositionCountChart
              v-if="showTrendChart"
              :metric="metricOf('MET-01')"
              :trend="trendsState.data"
              :granularity="granularity"
              :loading="trendsState.loading"
              :error="trendsState.error"
              @update:granularity="onGranularity"
            />
            <SkillTagChart
              v-if="showSkillChart"
              :metric="metricOf('MET-02')"
              :cooccurrence="skillCooccurrence"
              :filters="currentFilters"
              @drilldown="onTagDrilldown"
            />
            <AiRatioCard v-if="showAiRatioChart" :metric="metricOf('MET-03')" />
            <EnterpriseTrendChart
              v-if="showEnterpriseChart"
              :metric="metricOf('MET-04')"
              :metric-code="enterpriseCode"
              @update:metric-code="enterpriseCode = $event"
            />
            <SkillHeatRank v-if="showHeatChart" :metric="metricOf('MET-07')" :items="[]" />
            <RegionCompareChart
              v-if="showRegionChart"
              :metric="metricOf('MET-08')"
              :drilldown="drillState.data"
              :level="regionLevel"
              :loading="drillState.loading"
              :error="drillState.error"
              @update:level="onRegionLevel"
            />
          </div>
        </section>
        <p v-else class="chart-note" role="status">
          当前区间没有可绘制的趋势或分布。
        </p>

        <!--
          岗位结构透视：四张图全部由 summary.ranking 派生，与下方明细表同一次请求、同一份数据，
          不发新请求、不编造维度；明细空表时整块不出（没有数据就没有图）。
        -->
        <section v-if="showStructureCharts" class="band">
          <h3 class="band-title">
            <el-icon class="band-icon" aria-hidden="true"><PieChart /></el-icon>岗位结构透视
          </h3>
          <div class="charts">
            <BaseChart :option="rankOption" :height="260" empty-text="暂无岗位排行数据">
              <template #title>岗位需求排行（Top 10）</template>
              <template #caliber>与明细表同源</template>
            </BaseChart>
            <BaseChart :option="shareOption" :height="260" empty-text="暂无岗位分布数据">
              <template #title>岗位需求占比</template>
              <template #caliber>Top 8 + 其他</template>
            </BaseChart>
            <BaseChart v-if="cityOption" :option="cityOption" :height="260">
              <template #title>覆盖城市 Top 10（涉及岗位数）</template>
              <template #caliber>按明细行统计</template>
            </BaseChart>
            <BaseChart v-if="skillOption" :option="skillOption" :height="260">
              <template #title>核心技能 Top 10（涉及岗位数）</template>
              <template #caliber>按明细行统计</template>
            </BaseChart>
          </div>
        </section>

        <section v-if="showDetails" class="band">
          <h3 class="band-title">
            <el-icon class="band-icon" aria-hidden="true"><Tickets /></el-icon>
            {{ showQualityCard ? '岗位明细与数据质量' : '岗位需求明细' }}
          </h3>
          <div class="details">
            <PositionDetailTable
              v-if="showSummaryTable"
              :metric="metricOf('MET-09')"
              :rows="summaryRows"
              :loading="summaryState.loading"
              :error="summaryError"
            />
            <DataQualityCard v-if="showQualityCard" :metric="metricOf('MET-10')" />
          </div>
          <!-- BI-04 / P-84 第④条：未归一岗位不进排行，但仍在总数里。这句必须留在页面上，
               否则「总量 252、排行合计 142」看起来像算错（v4.80 随查询分析页并入）。 -->
          <p v-if="unrankedNote" class="unranked-note">{{ unrankedNote }}</p>
        </section>

        <!--
          暂不可计算：**整块不展示**（v5.06，见 `PENDING_SECTION_ENABLED` 的注释）。
          摘的是呈现，不是指标：这些项在页面上不出现，也不会被写成 0（BI-12 的边界见 spec v3.16 ②）。
          模板完好保留——恢复时把开关改回 true，无需动这里。
        -->
        <details v-if="PENDING_SECTION_ENABLED && pendingCards.length" class="pending">
          <summary class="pending-summary">
            <span class="pending-count">{{ pendingCards.length }}</span>
            <span class="pending-label">项指标暂不可计算</span>
            <span class="pending-hint">展开看原因，不计为零</span>
          </summary>

          <ul class="pending-list">
            <li
              v-for="card in pendingCards"
              :key="card.code"
              :data-metric="card.code"
              class="pending-item"
            >
              <p class="pending-head">
                <span class="pending-title">{{ card.title }}</span>
                <span class="pending-tag">不可计算</span>
              </p>
              <p class="pending-why">{{ plainReason(card.metric.reason) }}</p>
              <details class="tech">
                <summary class="tech-toggle">技术细节</summary>
                <p class="tech-body">{{ card.metric.reason || '未提供原因码（未映射原因）' }}</p>
              </details>
            </li>
          </ul>

          <div class="pending-extra">
            <p class="extra-title">另有 2 项能力暂未开放</p>
            <p class="extra-line">{{ SCORE_UNAVAILABLE }}</p>
            <p class="extra-line">{{ DISTRIBUTIONS_UNAVAILABLE }}</p>
            <p class="extra-note">这两项暂不提供数据，页面如实显示未开放状态，不显示占位分数。</p>
          </div>
        </details>

        <!--
          列表类指标（MET-09）：`batch` 只回一句「走明细接口取」，数值在明细表里。
          单独一行说清——它与「算不出」是两回事（v5.04 前把它混进折叠清单，用户
          以为明细表也坏了）。按编码认定，不按 reason 文本：MET-07 的 reason 是一样的。
        -->
        <p
          v-for="card in listMetricCards"
          :key="card.code"
          :data-metric="card.code"
          class="list-metric-note"
        >
          <span class="pending-title">{{ card.title }}</span>
          <span class="list-metric-why">
            是列表类指标，数值在上方「岗位需求明细」表里。
          </span>
        </p>

        <p v-if="lastDrillTag" class="drill-note">
          下钻携带筛选条件：{{ filterText }}、tagId={{ lastDrillTag }}
        </p>
        <div v-if="drillWarnings.length" class="warnings" role="status">
          <p v-for="(w, i) in drillWarnings" :key="i">下钻告警：{{ w }}</p>
        </div>
      </template>
    </template>
  </section>
</template>

<style scoped>
/*
 * 页头：标题 + 说明 + 右侧覆盖度，底下一道墨线分开；不叠不必要的排版眉标。
 * 底部一道细线把「页头」与「筛选/内容」分开，不靠又套一张卡片。
 */
.head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--ti-space-4);
  margin-bottom: var(--ti-space-4);
  padding-bottom: var(--ti-space-3);
  border-bottom: 1px solid var(--ti-color-border);
}

.head-main {
  min-width: 0;
}

.title {
  font-size: var(--ti-font-2xl);
  font-weight: 700;
  letter-spacing: -0.5px;
}

.subtitle {
  margin: var(--ti-space-1) 0 0;
  color: var(--ti-color-text-secondary);
  font-size: var(--ti-font-md);
}

/* 覆盖度一行：说清「这一屏有几项是真的」，比把 9 张卡都摆出来更省版面 */
.coverage {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0;
  font-size: var(--ti-font-xs);
  white-space: nowrap;
}

/* 两项各给一枚浅底标签：结论不同（算得出 / 算不出），不该长得一模一样 */
.coverage-ok,
.coverage-pending {
  display: inline-flex;
  align-items: center;
  padding: 2px var(--ti-space-2);
  border-radius: var(--ti-radius-sm);
}

.coverage-ok {
  color: var(--ti-color-success-text);
  background: var(--ti-color-success-bg);
}

.coverage-pending {
  color: var(--ti-color-warning-text);
  background: var(--ti-color-warning-bg);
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

/* 版面按「带」组织：一条小标题 + 一组内容，替代 9 张卡平铺。
   2026-12-08：组间距 20px、组内 12px，比原来更贴近参考图的高密度节奏。 */
.band {
  margin-top: var(--ti-space-5);
}

/* 小标题前的主色短竖条：与顶栏标题同款，给每一「带」一个起始锚点 */
.band-title {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  margin: 0 0 var(--ti-space-2);
  font-size: var(--ti-font-md);
  font-weight: 600;
  letter-spacing: 0.2px;
  color: var(--ti-color-text);
}

/* 区块题标图标：淡主色小方块，与指标卡图标同语言 */
.band-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-primary-bg);
  color: var(--ti-color-primary);
  font-size: 14px;
}

.band-title::before {
  content: '';
  width: 2px;
  height: 13px;
  flex: 0 0 2px;
  background: var(--ti-color-primary);
}

/*
 * KPI 主带：固定 6 轨、窄屏降轨，不用 auto-fit/auto-fill。
 * 指标数量会随筛选变化（算不出的卡整块消失）：auto-fit 会折叠空轨道把剩下的卡拉到半屏宽，
 * auto-fill 在 1280 宽会算出 5 轨、又出现「5+1」孤行。固定轨道数则任何数量都等宽、
 * 少的那几张只留空位，6 项时正好一条紧凑的指标带，与参考图的 KPI 行同密度。
 */
.kpi {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: var(--ti-space-3);
}

@media (max-width: 1400px) {
  .kpi {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 900px) {
  .kpi {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 620px) {
  .kpi {
    grid-template-columns: 1fr;
  }
}

.card {
  min-width: 0;
}

.charts {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  gap: var(--ti-space-3);
}

.details {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(360px, 1fr));
  gap: var(--ti-space-3);
}

/* 「另有 N 条未计入排行」：陈述性说明而非警告——差额是设计结果，不是错误。
   与 .chart-note 同底色但用次级文字色，避免看起来像报错。 */
.unranked-note {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-2) var(--ti-space-4);
  border-left: 3px solid var(--ti-color-border);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-subtle);
  color: var(--ti-color-text-secondary);
  font-size: var(--ti-font-sm);
  line-height: 1.6;
}

/* 没有可绘制数据时只留一行说明，不铺空图框 */
.chart-note {
  margin: var(--ti-space-4) 0 0;
  padding: var(--ti-space-3) var(--ti-space-4);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-elevated);
  color: var(--ti-color-text-secondary);
  font-size: var(--ti-font-sm);
}

/* ---- 暂不可计算：一条折叠区，不再和真数值抢位置 ---- */
.pending {
  margin-top: var(--ti-space-5);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  background: var(--ti-color-bg-elevated);
}

.pending-summary {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  padding: var(--ti-space-3) var(--ti-space-4);
  cursor: pointer;
  list-style: none;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.pending-summary::-webkit-details-marker {
  display: none;
}

/* 自绘展开箭头：默认三角在各浏览器基线不一，容易顶歪标题 */
.pending-summary::before {
  content: '▸';
  color: var(--ti-color-text-secondary);
  transition: transform var(--ti-motion-fast) ease-out;
}

.pending[open] > .pending-summary::before {
  transform: rotate(90deg);
}

.pending-count {
  font-weight: 600;
  color: var(--ti-color-text);
  font-variant-numeric: tabular-nums;
}

.pending-hint {
  margin-left: auto;
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-secondary);
}

.pending-list {
  margin: 0;
  padding: 0 var(--ti-space-4) var(--ti-space-4);
  list-style: none;
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(260px, 1fr));
  gap: var(--ti-space-2) var(--ti-space-4);
}

.pending-item {
  padding: var(--ti-space-3) 0;
  border-top: 1px solid var(--ti-color-border);
}

.pending-head {
  display: flex;
  align-items: baseline;
  gap: var(--ti-space-2);
  margin: 0 0 var(--ti-space-1);
}

.pending-title {
  font-size: var(--ti-font-sm);
  font-weight: 600;
  color: var(--ti-color-text);
}

.pending-tag {
  font-size: var(--ti-font-xs);
  color: var(--ti-color-info-text);
  background: var(--ti-color-info-bg);
  border-radius: var(--ti-radius-sm);
  padding: 1px var(--ti-space-2);
}

.pending-why {
  margin: 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
  line-height: var(--ti-line-normal);
}

.tech {
  margin-top: var(--ti-space-1);
}

.tech-toggle {
  font-size: var(--ti-font-xs);
  /* 12px 小字不能用 text-disabled（白底仅 2.6:1）：可点的东西必须看得清 */
  color: var(--ti-color-text-secondary);
  cursor: pointer;
}

.tech-body {
  margin: var(--ti-space-1) 0 0;
  font-size: var(--ti-font-xs);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
  background: var(--ti-color-bg-subtle);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2);
  word-break: break-word;
}

.pending-extra {
  padding: var(--ti-space-3) var(--ti-space-4);
  border-top: 1px solid var(--ti-color-border);
}

.extra-title {
  margin: 0 0 var(--ti-space-1);
  font-size: var(--ti-font-sm);
  font-weight: 600;
  color: var(--ti-color-text-secondary);
}

.extra-line,
.extra-note {
  margin: 0;
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-secondary);
}

.extra-note {
  margin-top: var(--ti-space-1);
  color: var(--ti-color-text-secondary);
}

/*
 * 列表类指标一行说明：与「不可计算」清单同处页面下部，但语义不同——
 * 一个说「这里没有数」，一个说「数在别处」。用左细线 + 浅底区分，不占卡片位。
 */
.list-metric-note {
  display: flex;
  align-items: baseline;
  gap: var(--ti-space-2);
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-2) var(--ti-space-4);
  border-left: 3px solid var(--ti-color-info-text);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-subtle);
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
}

.list-metric-why {
  color: var(--ti-color-text-secondary);
}

.drill-note {
  margin: var(--ti-space-4) 0 0;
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
</style>
