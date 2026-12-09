import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import type { Pinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import type { Component } from 'vue'
import type { BatchMetricVO, MetricVO } from '@/types/api.generated'

/**
 * 6.3.1 / 6.4 看板与查询前置交互测试（P-02，先红后绿）。
 *
 * <p>覆盖 6.3/6.4 的关键点：首屏 batch 恰 1 次、9 项指标（MET-05 已删除）、
 * 不可计算显示原因而非 0、空结果「无符合条件数据」、PP 文案不是「增长 x%」、
 * 默认时间窗（近 12 个自然月，首屏即有数）、清空后停在提示态、D-23 无紧缺分级字段、
 * 下钻带筛选且 warnings 可见、图表空/加载/错误/不可计算四态。
 *
 * <p><b>全部替身，不依赖真实后端与 ECharts。</b>jsdom 没有 `ResizeObserver`、
 * 也不提供 Canvas 尺寸，故 `BaseChart` 用一个能渲染四种状态文案的假组件替身：
 * 图表自身负责 loading / error，空与不可计算由 BaseChart 替身按 `option` / `value`
 * 渲染对应文案。其余相邻 api 模块、router、Element Plus 一律本地 mock。
 */

vi.mock('vue-router', () => ({
  useRoute: () => ({ query: {} }),
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  createRouter: vi.fn(),
  createWebHistory: vi.fn(),
}))

vi.mock('@/router', () => ({
  default: {
    push: vi.fn(),
    replace: vi.fn(),
    currentRoute: { value: { fullPath: '/dashboard' } },
  },
}))

vi.mock('element-plus', () => ({
  ElMessage: { error: vi.fn(), warning: vi.fn(), success: vi.fn(), info: vi.fn() },
  ElMessageBox: { alert: vi.fn() },
  // 看板区块题标用了 ElIcon（2026-12-09 图标化）；测试环境没有全局注册，给个透传桩
  ElIcon: { name: 'ElIcon', render: () => null },
}))

// 6.3.1 的核心替身：调用次数由这里断言，绝不放真实请求进 jsdom
vi.mock('@/api/metrics', () => ({
  batchMetrics: vi.fn(),
  getMetric: vi.fn(),
  getTrends: vi.fn(),
  getRegionDrilldown: vi.fn(),
  regions: vi.fn(),
  getMetricCatalog: vi.fn(),
}))

// 看板子树里被 import 到的相邻 api 模块也一并替身，避免牵出 axios / 路由整张图
vi.mock('@/api/query', () => ({
  getSummary: vi.fn(),
  getTrends: vi.fn(),
  getRegionDrilldown: vi.fn(),
  getFilterOptions: vi.fn(),
  DISTRIBUTIONS_UNAVAILABLE: '后端未提供分布端点（P-35）',
  getDistributions: vi.fn(() => {
    throw new Error('后端未提供分布端点（P-35）')
  }),
}))

vi.mock('@/api/governance', () => ({
  SCORE_UNAVAILABLE: '后端未提供质量评分端点（P-27）',
  getQualityScore: vi.fn(() => {
    throw new Error('后端未提供质量评分端点（P-27）')
  }),
  listDqIssues: vi.fn(),
}))

/** BaseChart 替身：把「空 / 有数据 / 不可计算」三种渲染结果落成可读文本。 */
vi.mock('@/components/BaseChart.vue', async () => {
  const { defineComponent: dc, h: hh } = await import('vue')
  return {
    default: dc({
      name: 'BaseChart',
      props: ['option', 'value', 'reason', 'emptyText', 'height'],
      setup(props, { slots }) {
        return () => {
          const state =
            props.value === null
              ? hh(
                  'div',
                  { class: 'chart-state-uncomputable' },
                  `当前口径下不可计算：${props.reason ?? ''}`,
                )
              : props.option === null
                ? hh('div', { class: 'chart-state-empty' }, String(props.emptyText ?? ''))
                : hh('div', { class: 'chart-state-data' }, '图表数据')
          return hh('div', { class: 'base-chart' }, [
            hh('div', { class: 'chart-title' }, slots.title ? slots.title() : []),
            hh('div', { class: 'chart-caliber' }, slots.caliber ? slots.caliber() : []),
            state,
          ])
        }
      },
    }),
  }
})

import {
  batchMetrics,
  getRegionDrilldown as metricsDrilldown,
  getTrends,
} from '@/api/metrics'
import {
  DISTRIBUTIONS_UNAVAILABLE,
  getDistributions,
  getFilterOptions,
  getRegionDrilldown as queryDrilldown,
  getSummary,
} from '@/api/query'
import { getQualityScore, SCORE_UNAVAILABLE } from '@/api/governance'
import { useFilterStore } from '@/stores/filter'
import DashboardView from '@/views/DashboardView.vue'
import PositionDetailTable from '@/components/PositionDetailTable.vue'
import DataQualityCard from '@/components/DataQualityCard.vue'
import RegionDrilldown from '@/components/RegionDrilldown.vue'
import PositionCountChart from '@/components/charts/PositionCountChart.vue'
import SkillTagChart from '@/components/charts/SkillTagChart.vue'
import AiRatioCard from '@/components/charts/AiRatioCard.vue'
import EnterpriseTrendChart from '@/components/charts/EnterpriseTrendChart.vue'
import SkillHeatRank from '@/components/charts/SkillHeatRank.vue'
import RegionCompareChart from '@/components/charts/RegionCompareChart.vue'

/** 9 项：MET-01~04、06~10。MET-05 已在 tasks v2.0 删除，不得回到清单里。 */
const CODES = [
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

/** 未映射的原因码：必须连同原始码一起显示，且不含数字 0，避免干扰「不显示 0」断言。 */
const UNCOMPUTABLE_REASON = '样本不足，分母缺失（登记偏差）'

function metric(overrides: Partial<MetricVO> = {}): MetricVO {
  return {
    value: 1284,
    delta: 0,
    deltaType: '',
    reason: '',
    // 版本里刻意不含 0：不可计算卡片的「不显示 0」断言针对数字 0，而非版本号里的字符
    calculatorVersion: 'v1.2',
    trackBreakdown: null,
    targetRate: 0,
    ...overrides,
  }
}

/** 9 项齐全，含 1 项 value=null+reason、1 项 MET-03 的 PP 差值。 */
function fullBatch(): BatchMetricVO {
  const metrics: Record<string, MetricVO> = {}
  for (const code of CODES) {
    metrics[code] = metric()
  }
  metrics['MET-02'] = metric({ value: null as unknown as number, reason: UNCOMPUTABLE_REASON })
  metrics['MET-03'] = metric({ value: 34.7, delta: 6.2, deltaType: 'PP' })
  return { metrics }
}

// 用 render 函数而不是 template 字符串：Vitest 下的 vue 是 runtime-only 构建，
// 字符串模板需要运行时编译器，stub 会退化成空组件甚至告警。
const silent = defineComponent({ render: () => h('div') })

/**
 * `FilterBar` 的替身必须**声明 props**（6.2.7）。
 *
 * <p>`silent` 那种只渲染空 div 的替身会把 props 丢掉，断言「选项传没传」就只能看文案——
 * 而空替身里根本没有文案，`not.toContain(...)` 恒成立，形成假绿。
 * 这里显式声明五个 prop，让用例能直接读 `props()`。
 */
const filterBarStub = defineComponent({
  name: 'FilterBar',
  props: ['modelValue', 'enterpriseOptions', 'positionOptions', 'tagOptions', 'enterpriseHint'],
  render() {
    return h('div', { 'data-filter-bar': '' })
  },
})

const passthrough = defineComponent({
  setup(_props, { slots }) {
    return () => h('span', slots.default ? slots.default() : [])
  },
})

/** 保留 MetricCard / UncomputableHint 真实渲染（PP 与不可计算文案就出自它们）。 */
const stubs = {
  FilterBar: filterBarStub,
  DataTable: silent,
  PositionCountChart: silent,
  SkillTagChart: silent,
  AiRatioCard: silent,
  EnterpriseTrendChart: silent,
  SkillHeatRank: silent,
  RegionCompareChart: silent,
  PositionDetailTable: silent,
  DataQualityCard: silent,
  BaseChart: silent,
  'el-tooltip': passthrough,
  'el-button': passthrough,
  'el-pagination': silent,
}

/** 只 stub Element Plus 全局件，让 DataTable 真实渲染以核对表头。 */
const realTableStubs = {
  'el-tooltip': passthrough,
  'el-button': passthrough,
  'el-pagination': silent,
}

function mountDashboard(pinia: Pinia) {
  setActivePinia(pinia)
  return mount(DashboardView, {
    global: { plugins: [pinia], stubs },
  })
}

function withTimeRange(pinia: Pinia): void {
  setActivePinia(pinia)
  useFilterStore().setTimeRange('2026-01-01', '2026-03-31')
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(batchMetrics).mockResolvedValue(fullBatch())
  // v4.80：查询分析并入看板后，明细区（MET-09）与指标同一次「查询」取数——
  // summary 从「只在技能下钻时发」变成首屏的第三份资源，故在公共 beforeEach 给默认空排行。
  vi.mocked(getSummary).mockResolvedValue({
    positionCount: metric(),
    ranking: [],
    activeDimensions: ['时间'],
  })
  // 默认趋势无点：与「库里还没有逐日数据」一致，页面因此不画空图框
  vi.mocked(getTrends).mockResolvedValue({
    metricCode: 'MET-01',
    granularity: 'quarter',
    points: [],
    message: '无符合条件数据',
  })
  // 默认三组选项为空：多数用例只关心指标与明细，筛选选项的接线由 6.2.7 单独覆盖
  vi.mocked(getFilterOptions).mockResolvedValue({
    positions: [],
    tags: [],
    enterprises: [],
    enterpriseReason: null,
  })
})

/** 两个 `YYYY-MM` 之间相隔几个月，用于断言默认区间的长度而不是写死日期。 */
function monthDistance(from: string, to: string): number {
  const [fy, fm] = from.split('-').map(Number)
  const [ty, tm] = to.split('-').map(Number)
  return (ty - fy) * 12 + (tm - fm)
}

describe('6.3.1 DashboardView 前置交互测试', () => {
  it('首屏默认按近 12 个自然月自动取数：batchMetrics 恰 1 次、带 9 项编码，不停在提示态', async () => {
    // 常驻数据：进来就有请求，不需要用户先自己选一个区间
    const pinia = createPinia()
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    expect(batchMetrics).toHaveBeenCalledTimes(1)
    expect(wrapper.text()).not.toContain('请先选择时间范围')

    const [params] = vi.mocked(batchMetrics).mock.calls[0]
    for (const code of CODES) {
      expect(params.metricCodes).toContain(code)
    }
    expect(params.metricCodes).not.toContain('MET-05')

    // 默认区间 = 近 12 个自然月：两端都是 YYYY-MM，且相差 11 个月
    expect(params.from).toMatch(/^\d{4}-\d{2}$/)
    expect(params.to).toMatch(/^\d{4}-\d{2}$/)
    expect(monthDistance(params.from as string, params.to as string)).toBe(11)
    wrapper.unmount()
  })

  it('筛选态默认非空，且「重置」回到默认区间而不是清成空时间窗', () => {
    const pinia = createPinia()
    setActivePinia(pinia)
    const store = useFilterStore()

    expect(store.state.startDate).toBeTruthy()
    expect(store.state.endDate).toBeTruthy()
    expect(
      monthDistance((store.state.startDate as string).slice(0, 7), (store.state.endDate as string).slice(0, 7)),
    ).toBe(11)

    store.setTimeRange(null, null)
    store.reset()
    expect(store.state.startDate).toBeTruthy()
    expect(store.state.endDate).toBeTruthy()
  })

  it('只渲染可计算的指标卡；算不出的不进 DOM（MET-05 不出现）', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    // fullBatch 里 MET-02 是 value=null —— v5.06 起「算不出」的项不再上页面，其余 8 项照旧
    expect(wrapper.findAll('[data-metric]')).toHaveLength(8)
    for (const code of CODES) {
      if (code === 'MET-02') continue
      expect(wrapper.find(`[data-metric="${code}"]`).exists()).toBe(true)
    }
    expect(wrapper.find('[data-metric="MET-02"]').exists()).toBe(false)
    expect(wrapper.find('[data-metric="MET-05"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('MET-05')
    expect(wrapper.text()).toContain('口径 v1.2')
    wrapper.unmount()
  })

  /**
   * v5.06：算不出的指标与「缺后端端点」的登记整块不展示。
   * 判据是**页面上不出现**，不是「显示成 0」——后者会违反 BI-12，前者只是不给没数值的东西留位置。
   */
  it('算不出的指标不展示：折叠区与「N 项暂不可计算」计数都不出，也不以 0 代替', async () => {
    // 真机形态（v5.04 起）：MET-01/03 有值；MET-04/06/07/08/10 算不出；
    // MET-09 是列表类——value 恒 null，但数值就在明细表里，单列一行指路。
    const batch = fullBatch()
    batch.metrics['MET-02'] = metric()
    for (const code of ['MET-04', 'MET-06', 'MET-07', 'MET-08', 'MET-10']) {
      batch.metrics[code] = metric({
        value: null as unknown as number,
        reason: '企业主体数取数尚未接入（tasks 5.1.3 缺口）：需要 ent_enterprise / v_enterprise_for_report',
      })
    }
    batch.metrics['MET-09'] = metric({
      value: null as unknown as number,
      reason: '列表类指标：走明细接口取（MET-07 见 /skills 热度、MET-09 见明细排行）',
    })
    vi.mocked(batchMetrics).mockResolvedValue(batch)
    // 明细数据源也没取到：这才是「不铺空表骨架」的前提（与 MET-09 的 value 无关）
    vi.mocked(getSummary).mockResolvedValue(null as unknown as never)

    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    // 只有能算的 3 项 + 列表类 1 行指路；5 项算不出的**不在 DOM 里**
    expect(wrapper.findAll('[data-metric]')).toHaveLength(4)
    expect(wrapper.findAll('.kpi [data-metric]')).toHaveLength(3)
    expect(wrapper.findAll('.list-metric-note[data-metric]')).toHaveLength(1)

    // 折叠区与首部计数一起消失（两处必须同开关，否则顶部说「5 项暂不可计算」而下方没有清单）
    expect(wrapper.find('details.pending').exists()).toBe(false)
    expect(wrapper.find('.pending-list').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('项指标暂不可计算')
    expect(wrapper.text()).not.toContain('暂不可计算')
    expect(wrapper.text()).toContain('3 项可计算')

    // 明细区只看明细数据源：summary 一次都没取到时不铺「表头 + 无符合条件数据」的空骨架
    // （v4.80 起不再由 MET-09/10 的 value 决定——MET-09 是列表类指标，value 恒 null）
    expect(wrapper.find('.details').exists()).toBe(false)
    wrapper.unmount()
  })

  /**
   * 回归：MET-07 也是列表类（`batch` 回同一句「走明细接口取」），但热度榜没有任何入口。
   * 若按 reason 分类把它一并挪进「见明细表」，就是给用户指一个不存在的去处。
   * v5.06 起两者都不展示，本条只钉「不能把 MET-07 归到见明细表」这一件事。
   */
  it('MET-07 不被当成「见明细表」', async () => {
    const batch = fullBatch()
    batch.metrics['MET-07'] = metric({
      value: null as unknown as number,
      reason: '列表类指标：走明细接口取（MET-07 见 /skills 热度、MET-09 见明细排行）',
    })
    batch.metrics['MET-09'] = metric({
      value: null as unknown as number,
      reason: '列表类指标：走明细接口取（MET-07 见 /skills 热度、MET-09 见明细排行）',
    })
    vi.mocked(batchMetrics).mockResolvedValue(batch)

    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    expect(wrapper.find('.list-metric-note[data-metric="MET-07"]').exists()).toBe(false)
    expect(wrapper.find('[data-metric="MET-07"]').exists()).toBe(false)
    expect(wrapper.findAll('.list-metric-note[data-metric]')).toHaveLength(1)
    expect(wrapper.find('.list-metric-note[data-metric="MET-09"]').exists()).toBe(true)
    wrapper.unmount()
  })

  it('业务视图不出现表名与任务号，后端原文不铺在页面上', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    // fullBatch 里 MET-02 带一条含表名的未映射原因码：该指标算不出，v5.06 起整条不展示，
    // 所以原文既不该出现在卡片上，也不该出现在任何「登记」区块里
    expect(wrapper.find('[data-metric="MET-02"]').exists()).toBe(false)
    const text = wrapper.text()
    expect(text).not.toContain(UNCOMPUTABLE_REASON)
    expect(text).not.toContain('tasks')
    expect(text).not.toContain('ent_enterprise')
    wrapper.unmount()
  })

  it('算不出的指标不显示 reason，也不以 0 代替', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    // MET-02 是 value=null：页面上既不出现它的卡，也不出现任何 0 冒充「本期为零」
    const text = wrapper.text()
    expect(text).not.toContain(UNCOMPUTABLE_REASON)
    expect(text).not.toContain('0.00')
    wrapper.unmount()
  })

  it('空结果显示「无符合条件数据」，不渲染数值卡', async () => {
    vi.mocked(batchMetrics).mockResolvedValue({ metrics: {} })
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    expect(wrapper.text()).toContain('无符合条件数据')
    expect(wrapper.findAll('[data-metric]')).toHaveLength(0)
    expect(wrapper.text()).not.toContain('0.00')
    wrapper.unmount()
  })

  it('MET-03 显示「+6.2 PP」，页面不含「增长」，也不把 PP 写成百分比增幅', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('+6.2 PP')
    // 禁止的是「增长 6.2%」这种把两个占比相减读成相对增幅的写法
    expect(text).not.toContain('增长')
    expect(text).not.toContain('+6.2%')
    // 占比指标的数值本身必须带 % 单位，否则「34.7」读不出是占比
    expect(wrapper.find('[data-metric="MET-03"]').text()).toContain('34.7%')
    wrapper.unmount()
  })

  it('时间窗必选：清空时间窗后停在提示态，不再发起批量请求', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()
    expect(batchMetrics).toHaveBeenCalledTimes(1)

    setActivePinia(pinia)
    useFilterStore().setTimeRange(null, null)
    await nextTick()
    await flushPromises()

    expect(batchMetrics).toHaveBeenCalledTimes(1)
    expect(wrapper.text()).toContain('请先选择时间范围')
    expect(wrapper.findAll('[data-metric]')).toHaveLength(0)
    wrapper.unmount()
  })

  it('缺端点的两项不在页面上登记，也不伪造零分或空数组', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    // v5.06：P-27 / P-35 的「后端未提供…端点」原属折叠区块尾，现在整块不展示；
    // 缺口只留在 tasks.md 与 spec 里，页面既不写这句开发者话术，也不拿 0 或空数组顶替
    const text = wrapper.text()
    expect(text).not.toContain(SCORE_UNAVAILABLE)
    expect(text).not.toContain(DISTRIBUTIONS_UNAVAILABLE)
    expect(text).not.toContain('不伪造结果')
    expect(text).not.toContain('0.00')
    wrapper.unmount()
  })

  it('D-23：页面不出现紧缺指数、紧缺状态与紧缺等级', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    const text = wrapper.text()
    expect(text).not.toContain('紧缺指数')
    expect(text).not.toContain('紧缺状态')
    expect(text).not.toContain('紧缺等级')
    wrapper.unmount()
  })

  it('趋势序列与指标同筛选：首屏取一次，粒度默认季度，起止与指标一致', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    // 指标走 batch（一次 9 项），趋势是另一份资源，单独一次——不在前端循环单项指标接口
    expect(batchMetrics).toHaveBeenCalledTimes(1)
    expect(getTrends).toHaveBeenCalledTimes(1)
    expect(vi.mocked(getTrends).mock.calls[0][0]).toMatchObject({
      granularity: 'quarter',
      from: '2026-01',
      to: '2026-03',
    })
    wrapper.unmount()
  })

  it('没有可绘数据时不铺空图框，只留一行说明', async () => {
    // 趋势无点、MET-04/07/08 不可计算、共现端点缺失：一张图都不该占版面
    const batch = fullBatch()
    for (const code of ['MET-04', 'MET-07', 'MET-08']) {
      batch.metrics[code] = metric({
        value: null as unknown as number,
        reason: '取数尚未接入（tasks 5.1.3 缺口）：需要 ent_enterprise',
      })
    }
    vi.mocked(batchMetrics).mockResolvedValue(batch)

    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    expect(wrapper.find('.charts').exists()).toBe(false)
    expect(wrapper.text()).toContain('当前区间没有可绘制的趋势或分布')

    // 趋势有数据点时才渲染图区
    vi.mocked(getTrends).mockResolvedValue({
      metricCode: 'MET-01',
      granularity: 'quarter',
      points: [{ period: '2026-01-05', value: 3, reason: '' }],
      message: '',
    })
    const pinia2 = createPinia()
    withTimeRange(pinia2)
    const withData = mountDashboard(pinia2)
    await flushPromises()
    expect(withData.find('.charts').exists()).toBe(true)
    wrapper.unmount()
    withData.unmount()
  })

  /**
   * v5.05 止损。两张卡在 MET-04 / MET-08 变成「可算」之后才浮出来，但数据源都不存在：
   * 企业趋势没有独立序列（`/analysis/trends` 是 MET-01 专用常量，父组件也从未传 `:trend`），
   * 区域对比的省级要求 `props.drilldown`、市级要求 `region`，而 `regionCode` 按 P-84 恒为 `null`。
   *
   * <p>判据是**一张画不出的卡都不渲染**，不是「渲染出来再报错」——上一版就是后者：
   * 点「市级」→ 40001 原文（「REQ-11 是两级下钻」）直接刷在业务界面上。
   */
  it('MET-04 / MET-08 可算也不铺画不出的图卡：无趋势卡、无区域卡、无「市级」入口、不发下钻请求', async () => {
    const marker = (name: string) =>
      defineComponent({ render: () => h('div', { 'data-chart': name }) })

    const pinia = createPinia()
    withTimeRange(pinia)
    setActivePinia(pinia)
    const wrapper = mount(DashboardView, {
      global: {
        plugins: [pinia],
        stubs: {
          ...stubs,
          EnterpriseTrendChart: marker('enterprise-trend'),
          RegionCompareChart: marker('region-compare'),
        },
      },
    })
    await flushPromises()

    // 两项都有数值，仍在核心指标带上——摘的是卡片，不是指标
    expect(wrapper.find('.kpi [data-metric="MET-04"]').exists()).toBe(true)
    expect(wrapper.find('.kpi [data-metric="MET-08"]').exists()).toBe(true)

    // 两张图卡不渲染
    expect(wrapper.find('[data-chart="enterprise-trend"]').exists()).toBe(false)
    expect(wrapper.find('[data-chart="region-compare"]').exists()).toBe(false)

    // 「点了才知道不行」的入口随卡片一起消失；也确认没有别的路径在挂载时就发下钻请求
    // （真发出去必然 40001：`regionCode` 恒为 null）
    expect(metricsDrilldown).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})

/** 6 个图表组件共用同一套四态判据：加载、错误、空、不可计算都要有明确反馈。 */
const CHART_COMPONENTS: { name: string; comp: Component }[] = [
  { name: 'PositionCountChart', comp: PositionCountChart },
  { name: 'SkillTagChart', comp: SkillTagChart },
  { name: 'AiRatioCard', comp: AiRatioCard },
  { name: 'EnterpriseTrendChart', comp: EnterpriseTrendChart },
  { name: 'SkillHeatRank', comp: SkillHeatRank },
  { name: 'RegionCompareChart', comp: RegionCompareChart },
]

describe('6.3 图表空 / 加载 / 错误 / 不可计算四态', () => {
  for (const { name, comp } of CHART_COMPONENTS) {
    it(`${name} 四态齐全，且空态与不可计算态不伪装成有数据`, () => {
      const loading = mount(comp, { props: { loading: true } })
      expect(loading.text()).toContain('正在加载')
      loading.unmount()

      const failed = mount(comp, { props: { error: '取数失败' } })
      expect(failed.text()).toContain('加载失败：取数失败')
      failed.unmount()

      const empty = mount(comp, { props: {} })
      expect(empty.find('.chart-state-empty').exists()).toBe(true)
      expect(empty.text()).not.toContain('图表数据')
      empty.unmount()

      const broken = mount(comp, {
        props: {
          metric: metric({ value: null as unknown as number, reason: UNCOMPUTABLE_REASON }),
        },
      })
      expect(broken.find('.chart-state-uncomputable').exists()).toBe(true)
      expect(broken.text()).toContain(UNCOMPUTABLE_REASON)
      expect(broken.text()).not.toContain('图表数据')
      broken.unmount()
    })
  }
})

describe('6.4 汇总明细（v4.80 并入看板）', () => {
  beforeEach(() => {
    vi.mocked(getSummary).mockResolvedValue({
      positionCount: metric(),
      ranking: [],
      activeDimensions: ['time'],
    })
    vi.mocked(queryDrilldown).mockResolvedValue({
      province: '江苏省',
      provinceTotal: '10',
      cities: [
        { city: '南京', count: '6' },
        { city: '苏州', count: '3' },
      ],
      warnings: ['部分市级样本未判定'],
      singleNode: false,
    })
  })

  it('明细与指标同一次查询取数：首屏 summary 恰 1 次，不逐项往返', async () => {
    const pinia = createPinia()
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    // 三份资源各一次：9 项指标（batch）、趋势序列、汇总明细（summary）
    expect(batchMetrics).toHaveBeenCalledTimes(1)
    expect(getTrends).toHaveBeenCalledTimes(1)
    expect(getSummary).toHaveBeenCalledTimes(1)
    // 明细区不再等用户点技能下钻才发请求（v4.65「数据常驻」口径）
    expect(wrapper.text()).not.toContain('请先选择时间范围')
    wrapper.unmount()
  })

  it('明细随指标同筛选：时间窗与筛选条件一并传给 summary（BI-11 同一口径）', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    const [params] = vi.mocked(getSummary).mock.calls[0] as [Record<string, unknown>]
    expect(params.from).toBe('2026-01')
    expect(params.to).toBe('2026-03')
    wrapper.unmount()
  })

  it('分布与下钻已下线，不再调用被移除的端点（P-84）', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    // 两个模块已删除：既不预演分布失败，也不发起省→市下钻
    expect(getDistributions).not.toHaveBeenCalled()
    expect(queryDrilldown).not.toHaveBeenCalled()
    const text = wrapper.text()
    expect(text).not.toContain('分布图')
    expect(text).not.toContain('紧缺指数')
    expect(text).not.toContain('紧缺状态')
    wrapper.unmount()
  })

  it('未计入排行的岗位仍进总数，差额在页面上说明（BI-04 / P-84 第④条）', async () => {
    // 总数 10、排行合计 8：差额 2 条是未归一/所属岗位停用的帖子，必须显式说明
    vi.mocked(getSummary).mockResolvedValue({
      positionCount: metric({ value: 10 }),
      ranking: [
        {
          positionName: '运维工程师',
          demandCount: '6',
          yoy: null as unknown as number,
          yoyReason: '基数为0',
          cities: ['南京'],
          coreSkills: ['SQL'],
        },
        {
          positionName: '数据分析师',
          demandCount: '2',
          yoy: null as unknown as number,
          yoyReason: '基数为0',
          cities: ['南京'],
          coreSkills: [],
        },
      ],
      activeDimensions: ['时间'],
    })
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('另有 2 条岗位未计入排行')
    expect(text).toContain('排行合计 8')
    wrapper.unmount()
  })

  it('差额为 0 时不渲染该行，避免正确情形下多一行噪音', async () => {
    vi.mocked(getSummary).mockResolvedValue({
      positionCount: metric({ value: 8 }),
      ranking: [
        {
          positionName: '运维工程师',
          demandCount: '8',
          yoy: null as unknown as number,
          yoyReason: '基数为0',
          cities: ['南京'],
          coreSkills: ['SQL'],
        },
      ],
      activeDimensions: ['时间'],
    })
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    expect(wrapper.text()).not.toContain('未计入排行')
    wrapper.unmount()
  })

  /**
   * 回归：MET-09 是**列表类指标**，后端恒返回 `value=null` + reason「走明细接口取」。
   * 明细区曾用 `computable('MET-09')` 当开关，于是这张表在看板上**从来没渲染过**——
   * 而原有用例只断言「不出现什么」，没有一条断言「明细真的出现」，所以全程绿灯。
   * 本条用真实 `PositionDetailTable` 渲染，锁住「表存在且带数据」。
   */
  it('看板真的渲染出明细表（不能用 MET-09 的 value 当开关）', async () => {
    // 与真实后端一致：MET-09 是列表类指标，batch 里 value 为 null + reason「走明细接口取」。
    // 早先的 fullBatch() 给它塞了 1284，正好与生产相反，于是一个「明细永不出现」的实现也能绿。
    const batch = fullBatch()
    batch.metrics['MET-09'] = metric({
      value: null as unknown as number,
      reason: '列表类指标：走明细接口取（MET-09 见明细排行）',
    })
    vi.mocked(batchMetrics).mockResolvedValue(batch)
    vi.mocked(getSummary).mockResolvedValue({
      positionCount: metric({ value: 3 }),
      ranking: [
        {
          positionName: '运维工程师',
          demandCount: '3',
          yoy: null as unknown as number,
          yoyReason: '基数为0',
          cities: ['南京'],
          coreSkills: ['SQL'],
        },
      ],
      activeDimensions: ['时间'],
    })
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mount(DashboardView, {
      global: {
        plugins: [pinia],
        // 只把明细表放回真实组件（其余图表仍用替身，避免 jsdom 画图）；
        // DataTable 也必须真实，否则行文本不会出现在 DOM 里
        stubs: {
          ...realTableStubs,
          FilterBar: silent,
          PositionCountChart: silent,
          SkillTagChart: silent,
          AiRatioCard: silent,
          EnterpriseTrendChart: silent,
          SkillHeatRank: silent,
          RegionCompareChart: silent,
          BaseChart: silent,
          DataQualityCard: silent,
        },
      },
    })
    await flushPromises()

    expect(wrapper.text()).toContain('岗位明细')
    expect(wrapper.text()).toContain('运维工程师')
    wrapper.unmount()
  })
})

describe('6.3/6.4 组件级登记与 D-23', () => {
  it('PositionDetailTable 只有四列，不出现紧缺指数与紧缺状态', () => {
    const wrapper = mount(PositionDetailTable, { global: { stubs: realTableStubs } })
    const text = wrapper.text()
    expect(text).not.toContain('紧缺指数')
    expect(text).not.toContain('紧缺状态')
    expect(text).toContain('无符合条件数据')
    // v3.17：同比 + 同比原因两列换成「覆盖城市」，故四列
    expect(wrapper.findAll('th')).toHaveLength(4)
    wrapper.unmount()
  })

  /**
   * v3.17：明细表以「覆盖城市」替代「同比」——系统只有一期数据，同比分母恒为 0，
   * 十行一样的「不可计算」等于一列废格。
   *
   * 同时钉住 v4.80 那条：有明细行时不得再讲「不可计算、请去明细接口看」——
   * 明细就在表里，这两句原文案只在空表时成立。
   */
  it('明细表展示覆盖城市四列，不再出现「同比 / 同比原因」', () => {
    const wrapper = mount(PositionDetailTable, {
      props: {
        metric: metric({ value: null as unknown as number, reason: '列表类指标：走明细接口取' }),
        rows: [
          {
            positionName: '运维工程师',
            demandCount: '22',
            yoy: null as unknown as number,
            yoyReason: '基数为0',
            cities: ['沈阳', '福州'],
            coreSkills: ['SQL'],
          },
        ],
      },
      global: { stubs: realTableStubs },
    })
    const text = wrapper.text()
    expect(text).toContain('运维工程师')
    expect(text).toContain('沈阳、福州')
    expect(text).not.toContain('请到对应明细接口查看')
    expect(text).not.toContain('未返回岗位明细行')

    // 四列，且同比那两列彻底不在表头（口径仍保留在接口字段里，只是不展示）
    const headers = wrapper.findAll('th').map((th) => th.text())
    expect(headers).toHaveLength(4)
    expect(headers.join('|')).not.toContain('同比')
    expect(headers.join('|')).toContain('覆盖城市')
    // 没有分母就不该出现「不可计算」这列文本
    expect(text).not.toContain('不可计算')
    wrapper.unmount()
  })

  it('无城市数据时显示「—」，不显示空串或 null', () => {
    const wrapper = mount(PositionDetailTable, {
      props: {
        rows: [
          {
            positionName: '运维工程师',
            demandCount: '5',
            yoy: null as unknown as number,
            yoyReason: '基数为0',
            cities: [],
            coreSkills: [],
          },
        ],
      },
      global: { stubs: realTableStubs },
    })
    const text = wrapper.text()
    expect(text).toContain('—')
    expect(text).not.toContain('null')
    wrapper.unmount()
  })

  it('城市多于 3 个时收尾成「等 N 城」，不把一格撑成一行', () => {
    const wrapper = mount(PositionDetailTable, {
      props: {
        rows: [
          {
            positionName: 'Java 开发工程师',
            demandCount: '30',
            yoy: null as unknown as number,
            yoyReason: '基数为0',
            cities: ['北京', '郑州', '济南', '合肥', '苏州'],
            coreSkills: [],
          },
        ],
      },
      global: { stubs: realTableStubs },
    })
    const text = wrapper.text()
    expect(text).toContain('北京、郑州、济南 等 5 城')
    expect(text).not.toContain('合肥')
    wrapper.unmount()
  })

  /**
   * v4.93：数据质量明细卡从看板摘除（与质量台账页同一个裁决），
   * 摘的是卡片不是指标——MET-10 仍随 batch 取数、仍在 `[data-metric]` 九项里。
   * 注意别把这条读成「数值可见」：本用例的 mock 让 MET-10 可计算（进主带），
   * 真机当前该指标 `value=null`（5.1.3 授权缺口），v5.06 前落在「N 项暂不可计算」折叠清单里，
   * 该清单现已整块隐去——换句话说，MET-10 的数值在页面上同样看不到。
   */
  it('看板不再挂数据质量明细卡，但 MET-10 仍在九项指标里', async () => {
    const pinia = createPinia()
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    expect(wrapper.findComponent(DataQualityCard).exists()).toBe(false)
    expect(getQualityScore).not.toHaveBeenCalled()
    // 指标卡还在（标题取自 METRIC_TITLES.MET-10）
    expect(wrapper.text()).toContain('数据质量')
    wrapper.unmount()
  })

  it('DataQualityCard 显式登记质量评分端点缺失，不伪造评分', () => {
    const wrapper = mount(DataQualityCard, {
      global: {
        stubs: {
          DataTable: silent,
          'el-tooltip': passthrough,
          'el-button': passthrough,
          'el-pagination': silent,
        },
      },
    })
    expect(getQualityScore).toHaveBeenCalled()
    const text = wrapper.text()
    expect(text).toContain(SCORE_UNAVAILABLE)
    expect(text).toContain('不显示质量评分')
    expect(text).not.toContain('0.00')
    wrapper.unmount()
  })

  it('SkillTagChart 下钻回抛当前 filters，且不展示紧缺分级字段', async () => {
    const wrapper = mount(SkillTagChart, {
      props: {
        cooccurrence: {
          tagId: 'T-1',
          items: [{ tagId: 'T-9', name: '工业视觉', count: 12, support: 0.4 }],
        },
        filters: { from: '2026-01', to: '2026-03', region: 'JS' },
      },
    })
    const text = wrapper.text()
    expect(text).not.toContain('紧缺指数')
    expect(text).not.toContain('紧缺状态')
    expect(text).toContain('下钻携带的筛选条件')

    await wrapper.find('.drill-list button').trigger('click')
    const payload = wrapper.emitted('drilldown')?.[0]?.[0] as {
      tagId: string
      filters: Record<string, string | null>
    }
    expect(payload.tagId).toBe('T-9')
    expect(payload.filters).toMatchObject({ from: '2026-01', to: '2026-03', region: 'JS' })
    wrapper.unmount()
  })

  it('RegionDrilldown 合计不一致告警、warnings、带筛选回抛与四态', async () => {
    const wrapper = mount(RegionDrilldown, {
      props: {
        drilldown: {
          province: '江苏省',
          provinceTotal: '10',
          cities: [
            { city: '南京', count: '6' },
            { city: '苏州', count: '3' },
          ],
          warnings: ['部分市级样本未判定'],
          singleNode: false,
        },
        filters: { from: '2026-01', region: 'JS' },
      },
    })
    expect(wrapper.text()).toContain('不一致')
    expect(wrapper.text()).toContain('后端告警：部分市级样本未判定')
    expect(wrapper.text()).toContain('下钻携带筛选条件')

    await wrapper.find('button.btn').trigger('click')
    const payload = wrapper.emitted('drilldown')?.[0]?.[0] as {
      region: string
      filters: Record<string, string | null>
    }
    expect(payload.region).toBe('江苏省')
    expect(payload.filters).toMatchObject({ from: '2026-01', region: 'JS' })
    wrapper.unmount()

    const loading = mount(RegionDrilldown, { props: { loading: true } })
    expect(loading.text()).toContain('正在加载')
    loading.unmount()
    const failed = mount(RegionDrilldown, { props: { error: '取数失败' } })
    expect(failed.text()).toContain('加载失败：取数失败')
    failed.unmount()
    const empty = mount(RegionDrilldown, { props: {} })
    expect(empty.text()).toContain('无符合条件数据')
    empty.unmount()
  })
})

/**
 * 6.2.7 看板筛选下拉（plan v0.67；REQ-10 / AC-13 / BI-08）。
 *
 * <p>用户报的是「企业 / 岗位 / 技能三个下拉都只有『不限』」。根因不是组件写死，
 * 而是父组件从未传过选项——`FilterBar` 的三个 prop 一直存在。故这里断言的是
 * **props 被正确传下去**，而不是「页面上出现了某个词」：后者在空替身里恒成立。
 */
describe('6.2.7 看板筛选下拉接线', () => {
  it('首屏取 1 次选项，三组按 {value,label} 传给 FilterBar，且不随查询重取', async () => {
    vi.mocked(getFilterOptions).mockResolvedValue({
      positions: [{ id: '1', name: 'Java 开发工程师', category: '软件研发' }],
      tags: [{ id: '301', name: 'Spring Boot', category: '工具' }],
      enterprises: [{ enterpriseId: '11', enterpriseName: '示例科技（南京）有限公司' }],
      enterpriseReason: null,
    })
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    const bar = wrapper.findComponent({ name: 'FilterBar' })
    expect(bar.exists()).toBe(true)
    expect(bar.props('positionOptions')).toEqual([{ value: '1', label: 'Java 开发工程师' }])
    expect(bar.props('tagOptions')).toEqual([{ value: '301', label: 'Spring Boot' }])
    expect(bar.props('enterpriseOptions')).toEqual([
      { value: '11', label: '示例科技（南京）有限公司' },
    ])
    expect(bar.props('enterpriseHint')).toBeNull()
    // 与时间窗无关：首屏一次即可，切时间不该重新拉选项
    expect(getFilterOptions).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('教师：企业组为空且原因透传（下拉置灰有解释，不是「库里没有企业」）', async () => {
    vi.mocked(getFilterOptions).mockResolvedValue({
      positions: [{ id: '1', name: 'Java 开发工程师', category: '软件研发' }],
      tags: [],
      enterprises: [],
      enterpriseReason:
        '教师账号的数据范围是「校内明细 + 校外聚合」，按企业筛选会定位到具体校外企业，故不提供企业选项',
    })
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    const bar = wrapper.findComponent({ name: 'FilterBar' })
    expect(bar.props('enterpriseOptions')).toEqual([])
    expect(bar.props('enterpriseHint')).toContain('校外企业')
    wrapper.unmount()
  })

  it('选项接口失败只降级筛选栏：三个下拉为空，指标照常渲染', async () => {
    vi.mocked(getFilterOptions).mockRejectedValue(new Error('筛选选项不可用'))
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    const bar = wrapper.findComponent({ name: 'FilterBar' })
    expect(bar.props('positionOptions')).toEqual([])
    expect(bar.props('tagOptions')).toEqual([])
    expect(bar.props('enterpriseOptions')).toEqual([])
    // 三个 useAsync 各自独立：选项失败没有把指标与明细一起打进错误态
    expect(wrapper.findAll('[data-metric]').length).toBeGreaterThan(0)
    wrapper.unmount()
  })
})

/**
 * 6.2.9 / 6.2.10（plan v0.68）：筛选真正生效，空表不再谎称「不可计算」。
 *
 * <p>两条针对的都是**界面上看不见的错**：
 * ① 企业筛选选了却只影响明细、不影响六张卡——接口 200、页面不报错，只有数字对不上；
 * ② 明细空表（该企业需求全未归一）被渲染成「当前口径下不可计算」，而 MET-09 的
 * `value` 本来就是 null（列表类），于是任何空表都会显示这句话。
 */
describe('6.2.9 筛选生效与空表语义', () => {
  it('按企业查询时 batchMetrics 带上 enterpriseId / tagId（不再只传岗位）', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    const bar = wrapper.findComponent({ name: 'FilterBar' })
    expect(bar.exists()).toBe(true)
    const next = { ...useFilterStore().state, enterpriseId: '4', tagId: '39' }
    bar.vm.$emit('update:modelValue', next)
    bar.vm.$emit('change', next)
    await flushPromises()

    const lastCall = vi.mocked(batchMetrics).mock.calls.at(-1)
    expect(lastCall?.[0]).toMatchObject({ enterpriseId: '4', tagId: '39' })
    // 明细与指标用同一组条件：一个筛了一个没筛，就是同屏两套口径
    const lastSummary = vi.mocked(getSummary).mock.calls.at(-1)
    expect(lastSummary?.[0]).toMatchObject({ enterpriseId: '4', tagId: '39' })
    wrapper.unmount()
  })

  it('明细空表不写「不可计算」：显示空态与未归一差额说明', async () => {
    vi.mocked(getSummary).mockResolvedValue({
      positionCount: metric({ value: 9 as unknown as number }),
      ranking: [],
      activeDimensions: ['时间', '企业'],
    })
    const pinia = createPinia()
    withTimeRange(pinia)
    setActivePinia(pinia)
    // 明细表与表格**不 stub**：public stubs 把 PositionDetailTable 换成了空 div，
    // 在那种替身上断言「没有 .uncomputable」恒成立——正是 v5.05 记下的假绿形态
    const wrapper = mount(DashboardView, {
      global: { plugins: [pinia], stubs: { ...stubs, PositionDetailTable: false, DataTable: false } },
    })
    await flushPromises()

    expect(wrapper.find('.uncomputable').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('当前口径下不可计算')
    expect(wrapper.text()).toContain('无符合条件数据')
    expect(wrapper.text()).toContain('另有 9 条岗位未计入排行')
    wrapper.unmount()
  })

  it('PositionDetailTable 空表且 metric.value=null 时也不渲染不可计算提示', () => {
    const wrapper = mount(PositionDetailTable, {
      props: {
        metric: metric({ value: null as unknown as number, reason: '列表类指标：走明细接口取' }),
        rows: [],
      },
      global: { stubs: realTableStubs },
    })
    expect(wrapper.find('.uncomputable').exists()).toBe(false)
    expect(wrapper.text()).toContain('无符合条件数据')
    expect(wrapper.text()).not.toContain('走明细接口取')
    wrapper.unmount()
  })
})
