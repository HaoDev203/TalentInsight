<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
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
import { DISTRIBUTIONS_UNAVAILABLE, getSummary } from '@/api/query'
import type { SummaryParams } from '@/api/query'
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
 * <p><b>版面按「能算 / 不能算」两分，而不是九宫格平铺。</b>9 项里当前只有 3 项有取数实现，
 * 若等权平铺，6 段「不可计算」说明会和 3 个真数值抢同样大小的位置，页面看起来像半成品。
 * 所以：能算的进「核心指标」带并给单位；不能算的折进一条「N 项暂不可计算」，
 * 展开才看清单。**折叠不等于隐藏**：9 项都在 DOM 里（`[data-metric]` 仍是 9 个），
 * 计数与原因可查，只是不占主版面。
 *
 * <p><b>技术诊断不出现在默认视图。</b>后端把 `UnsupportedOperationException` 的原文
 * （含表名、视图名、tasks 编号）当 `reason` 下发，直接铺在卡片上对业务用户毫无意义。
 * 页面默认只给人话（`plainReason`），原文收进每条下面的「技术细节」。
 *
 * <p><b>空 / 不可计算 / 缺失能力分开登记。</b>`metrics: {}` 是「无符合条件数据」，
 * 不铺 9 张空卡；`value=null` 由原因说明承载，不回落成 0；质量评分（P-27）
 * 与分布取数（P-35）后端根本没有端点，页面只显示原因，不伪造零分或空数组。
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

/** 卡片标题只用中文名：指标码不落到页面上，避免删掉的编码以文案形式回来。 */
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
 * 单位与小数位：不写单位是「252.00」这类数字让人读不懂的主因。
 * 计数类取整（岗位数没有 0.5 个），占比保留 1 位（7.5% 比 7.50% 好读）。
 */
const METRIC_DISPLAY: Record<string, { unit: string; precision: number }> = {
  'MET-01': { unit: ' 个', precision: 0 },
  'MET-02': { unit: ' 条', precision: 0 },
  'MET-03': { unit: '%', precision: 1 },
}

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
    return
  }
  const params: BatchMetricParams = {
    metricCodes: METRIC_CODES.join(','),
    from: month(draft.startDate),
    to: month(draft.endDate),
  }
  if (draft.regionCode) params.region = draft.regionCode
  if (draft.positionId) params.positionId = draft.positionId
  void metrics.run(params)
  void trends.run(trendParams())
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
  void load()
})
onBeforeUnmount(() => {
  metrics.cancel()
  trends.cancel()
  drill.cancel()
  summary.cancel()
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
  }))
})

/** 有数值的进主带，没数值的进折叠区——分组按 value 判定，不按指标码写死。 */
const kpiCards = computed(() => allCards.value.filter((card) => isComputable(card.metric)))
const pendingCards = computed(() => allCards.value.filter((card) => !isComputable(card.metric)))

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
const showEnterpriseChart = computed(() => computable('MET-04'))
const showHeatChart = computed(() => computable('MET-07'))
const showRegionChart = computed(() => computable('MET-08'))

/**
 * 明细区同理：岗位明细表与质量台账的数据源都没接通时，两块「表头 + 无符合条件数据」
 * 的空表骨架只会让人以为页面坏了。没有可用数据就整块不出，登记进下方清单。
 */
const showDetails = computed(() => computable('MET-09') || computable('MET-10'))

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
      <h2 class="title">产业数据看板</h2>
      <p class="subtitle">
        {{ DEFAULT_RANGE_LABEL }}（{{ windowText }}）自动取数，一次批量、同一取数时点。
      </p>
      <p v-if="metricsState.data" class="coverage">
        <span class="coverage-ok">{{ kpiCards.length }} 项可计算</span>
        <span v-if="pendingCards.length" class="coverage-pending">
          · {{ pendingCards.length }} 项暂不可计算
        </span>
      </p>
    </header>

    <FilterBar :model-value="draft" @update:model-value="onFieldChange" @change="onSubmit" />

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
          <h3 class="band-title">核心指标</h3>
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
              />
            </article>
          </div>
          <p v-else class="state" role="status">
            当前区间内暂无可计算指标，原因见下方「暂不可计算」清单。
          </p>
        </section>

        <!-- 图表只在真有数据时占版面：空图框不是信息，是噪音 -->
        <section v-if="hasAnyChart" class="band">
          <h3 class="band-title">趋势与分布</h3>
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
          当前区间没有可绘制的趋势或分布：趋势序列无数据点，其余图表的数据源见下方登记。
        </p>

        <section v-if="showDetails" class="band">
          <h3 class="band-title">岗位明细与数据质量</h3>
          <div class="details">
            <PositionDetailTable
              :metric="metricOf('MET-09')"
              :rows="summaryRows"
              :loading="summaryState.loading"
              :error="summaryError"
            />
            <DataQualityCard :metric="metricOf('MET-10')" />
          </div>
        </section>

        <!--
          暂不可计算：折叠，但不隐藏。9 项都在 DOM 里（各带 data-metric），
          默认只给一句人话，后端原文收进「技术细节」——表名与任务号不属于业务界面。
        -->
        <details v-if="pendingCards.length" class="pending">
          <summary class="pending-summary">
            <span class="pending-count">{{ pendingCards.length }}</span>
            <span class="pending-label">项指标暂不可计算</span>
            <span class="pending-hint">展开看原因 · 不计为零</span>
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
            <p class="extra-title">另有 2 项能力缺少后端端点</p>
            <p class="extra-line">{{ SCORE_UNAVAILABLE }}</p>
            <p class="extra-line">{{ DISTRIBUTIONS_UNAVAILABLE }}</p>
            <p class="extra-note">缺失端点不返回零分或空数组，页面不伪造结果。</p>
          </div>
        </details>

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
.head {
  margin-bottom: var(--ti-space-4);
}

.title {
  font-size: 22px;
  letter-spacing: -0.3px;
}

.subtitle {
  margin: 2px 0 0;
  color: var(--ti-color-text-secondary);
  font-size: var(--ti-font-sm);
}

/* 覆盖度一行：说清「这一屏有几项是真的」，比把 9 张卡都摆出来更省版面 */
.coverage {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-xs);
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

/* 版面按「带」组织：一条小标题 + 一组内容，替代 9 张卡平铺 */
.band {
  margin-top: var(--ti-space-6);
}

/* 小标题前的主色短竖条：与顶栏标题同款，给每一「带」一个起始锚点 */
.band-title {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  margin: 0 0 var(--ti-space-3);
  font-size: var(--ti-font-md);
  font-weight: 600;
  letter-spacing: 0.2px;
  color: var(--ti-color-text);
}

.band-title::before {
  content: '';
  width: 3px;
  height: 14px;
  flex: 0 0 3px;
  border-radius: 2px;
  background: var(--ti-gradient-brand);
}

.kpi {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: var(--ti-space-4);
}

.card {
  min-width: 0;
}

.charts {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  gap: var(--ti-space-4);
}

.details {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(360px, 1fr));
  gap: var(--ti-space-4);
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
