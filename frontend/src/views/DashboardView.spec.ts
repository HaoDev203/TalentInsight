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
  getRegionDrilldown as queryDrilldown,
  getSummary,
} from '@/api/query'
import { getQualityScore, SCORE_UNAVAILABLE } from '@/api/governance'
import { useFilterStore } from '@/stores/filter'
import DashboardView from '@/views/DashboardView.vue'
import AnalysisView from '@/views/AnalysisView.vue'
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
const passthrough = defineComponent({
  setup(_props, { slots }) {
    return () => h('span', slots.default ? slots.default() : [])
  },
})

/** 保留 MetricCard / UncomputableHint 真实渲染（PP 与不可计算文案就出自它们）。 */
const stubs = {
  FilterBar: silent,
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

/** 查询页：FilterBar / DataTable 替身，RegionDrilldown 与 MetricCard 保留真实渲染。 */
const analysisStubs = {
  FilterBar: silent,
  DataTable: silent,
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

function mountAnalysis(pinia: Pinia) {
  setActivePinia(pinia)
  return mount(AnalysisView, {
    global: { plugins: [pinia], stubs: analysisStubs },
  })
}

function withTimeRange(pinia: Pinia): void {
  setActivePinia(pinia)
  useFilterStore().setTimeRange('2026-01-01', '2026-03-31')
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(batchMetrics).mockResolvedValue(fullBatch())
  // 默认趋势无点：与「库里还没有逐日数据」一致，页面因此不画空图框
  vi.mocked(getTrends).mockResolvedValue({
    metricCode: 'MET-01',
    granularity: 'quarter',
    points: [],
    message: '无符合条件数据',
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

  it('渲染 9 项指标卡（MET-05 不出现）且口径版本角标可见', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    expect(wrapper.findAll('[data-metric]')).toHaveLength(9)
    for (const code of CODES) {
      expect(wrapper.find(`[data-metric="${code}"]`).exists()).toBe(true)
    }
    expect(wrapper.find('[data-metric="MET-05"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('MET-05')
    expect(wrapper.text()).toContain('口径 v1.2')
    wrapper.unmount()
  })

  it('按「能算 / 不能算」分带：可计算进主带，不可计算折进一条，9 项仍全部可查', async () => {
    // 真实后端就是 3 项有取数、6 项抛 UnsupportedOperationException（tasks 5.1.3 缺口）
    const batch = fullBatch()
    batch.metrics['MET-02'] = metric()
    for (const code of ['MET-04', 'MET-06', 'MET-07', 'MET-08', 'MET-09', 'MET-10']) {
      batch.metrics[code] = metric({
        value: null as unknown as number,
        reason: '企业主体数取数尚未接入（tasks 5.1.3 缺口）：需要 ent_enterprise / v_enterprise_for_report',
      })
    }
    vi.mocked(batchMetrics).mockResolvedValue(batch)

    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    // 折叠不等于隐藏：9 项都在页面上，计数与原因可查
    expect(wrapper.findAll('[data-metric]')).toHaveLength(9)
    expect(wrapper.findAll('.kpi [data-metric]')).toHaveLength(3)
    expect(wrapper.findAll('.pending-list [data-metric]')).toHaveLength(6)

    // 折叠区默认收起，主版面不再被 6 段长文案占满
    expect(wrapper.find('details.pending').attributes('open')).toBeUndefined()
    expect(wrapper.text()).toContain('6 项暂不可计算')
    expect(wrapper.text()).toContain('3 项可计算')

    // 明细表与质量台账同样没数据源：不留「表头 + 无符合条件数据」的空表骨架
    expect(wrapper.find('.details').exists()).toBe(false)
    wrapper.unmount()
  })

  it('业务视图不出现表名与任务号，后端原文收进「技术细节」', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    const card = wrapper.find('[data-metric="MET-02"]')
    // 默认视图只给人话
    expect(card.find('.pending-why').text()).toContain('暂不可计算')
    expect(card.find('.pending-why').text()).not.toContain('tasks')
    expect(card.find('.pending-why').text()).not.toContain('ent_enterprise')
    // 原文仍在，只是收在技术细节里，可核对不丢失
    expect(card.find('.tech-body').text()).toContain(UNCOMPUTABLE_REASON)
    wrapper.unmount()
  })


  it('不可计算卡片显示 reason 且不显示 0', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    const card = wrapper.find('[data-metric="MET-02"]')
    expect(card.text()).toContain('不可计算')
    expect(card.text()).toContain(UNCOMPUTABLE_REASON)
    // 不可计算时整张卡片不得出现独立的数字 0（0 会被读成「该指标为零」）
    expect(card.text()).not.toMatch(/\b0\b/)
    expect(card.text()).not.toContain('0.00')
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

  it('score / distributions 缺失显式说明，不伪造零分或空数组', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountDashboard(pinia)
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain(SCORE_UNAVAILABLE)
    expect(text).toContain(DISTRIBUTIONS_UNAVAILABLE)
    expect(text).toContain('不伪造结果')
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

  it('区域下钻的后端 warnings 在页面上可见', async () => {
    vi.mocked(metricsDrilldown).mockResolvedValue({
      province: '江苏省',
      provinceTotal: '12',
      cities: [
        { city: '南京', count: '7' },
        { city: '苏州', count: '5' },
      ],
      warnings: ['部分市级样本未判定'],
      singleNode: false,
    })
    const levelStub = defineComponent({
      emits: ['update:level'],
      setup(_props, { emit }) {
        return () =>
          h(
            'button',
            { type: 'button', class: 'stub-level', onClick: () => emit('update:level', 'city') },
            '市级',
          )
      },
    })

    const pinia = createPinia()
    withTimeRange(pinia)
    setActivePinia(pinia)
    const wrapper = mount(DashboardView, {
      global: { plugins: [pinia], stubs: { ...stubs, RegionCompareChart: levelStub } },
    })
    await flushPromises()
    await wrapper.find('.stub-level').trigger('click')
    await flushPromises()

    expect(metricsDrilldown).toHaveBeenCalledTimes(1)
    expect(wrapper.text()).toContain('下钻告警：部分市级样本未判定')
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

describe('6.4 查询与下钻', () => {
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

  it('查询分析首屏按月默认区间自动取数；清空时间窗后才停在提示态', async () => {
    const pinia = createPinia()
    const wrapper = mountAnalysis(pinia)
    await flushPromises()

    // 常驻数据：进来就取数，不停在提示态
    expect(getSummary).toHaveBeenCalledTimes(1)
    expect(wrapper.text()).not.toContain('请先选择时间范围')

    setActivePinia(pinia)
    useFilterStore().setTimeRange(null, null)
    await nextTick()
    await flushPromises()

    // 清空后不再追加请求，且退回提示态（不回落成「全部时间」）
    expect(getSummary).toHaveBeenCalledTimes(1)
    expect(wrapper.text()).toContain('请先选择时间范围')
    wrapper.unmount()
  })

  it('首屏 summary 恰一次；分布与下钻已下线，不再调用被移除的端点（P-84）', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountAnalysis(pinia)
    await flushPromises()

    expect(getSummary).toHaveBeenCalledTimes(1)
    // 两个模块已删除：既不预演分布失败，也不发起省→市下钻
    expect(getDistributions).not.toHaveBeenCalled()
    expect(queryDrilldown).not.toHaveBeenCalled()
    const text = wrapper.text()
    expect(text).not.toContain('分布图')
    expect(text).not.toContain('下钻')
    expect(text).not.toContain('紧缺指数')
    expect(text).not.toContain('紧缺状态')
    wrapper.unmount()
  })

  it('空结果显示「无符合条件数据」，不铺全零表', async () => {
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountAnalysis(pinia)
    await flushPromises()

    expect(wrapper.text()).toContain('无符合条件数据')
    expect(wrapper.text()).not.toContain('0.00')
    wrapper.unmount()
  })

  it('未计入排行的岗位仍进总数，差额在页面上说明（BI-04）', async () => {
    // 总数 10、排行合计 8：差额 2 条是未归一/所属岗位停用的帖子，必须显式说明
    vi.mocked(getSummary).mockResolvedValue({
      positionCount: metric({ value: 10 }),
      ranking: [
        {
          positionName: '运维工程师',
          demandCount: '6',
          yoy: null as unknown as number,
          yoyReason: '基数为0',
          coreSkills: ['SQL'],
        },
        {
          positionName: '数据分析师',
          demandCount: '2',
          yoy: null as unknown as number,
          yoyReason: '基数为0',
          coreSkills: [],
        },
      ],
      activeDimensions: ['时间'],
    })
    const pinia = createPinia()
    withTimeRange(pinia)
    const wrapper = mountAnalysis(pinia)
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('另有 2 条岗位未计入排行')
    expect(text).toContain('排行合计 8')
    wrapper.unmount()
  })
})

describe('6.3/6.4 组件级登记与 D-23', () => {
  it('PositionDetailTable 只有五列，不出现紧缺指数与紧缺状态', () => {
    const wrapper = mount(PositionDetailTable, { global: { stubs: realTableStubs } })
    const text = wrapper.text()
    expect(text).not.toContain('紧缺指数')
    expect(text).not.toContain('紧缺状态')
    expect(text).toContain('无符合条件数据')
    expect(wrapper.findAll('th')).toHaveLength(5)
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
