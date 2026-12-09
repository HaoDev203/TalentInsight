import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia, type Pinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * 6.8.9 紧缺分析页交互测试（tasks 6.8.5/6.8.6/6.8.9；AC-13、AC-46、OI-18、BI-08）。
 *
 * <p>锁三件事：**下钻必须带时间窗**（原来只传 `topN`，后端按 AC-13 必回 40001）、
 * **清单按引用频次降序**（不是后端返回顺序，也不是字典序）、
 * **教师态是「待裁定」而不是「加载失败」**（spec 4.4 该格为 △，OI-18 默认拒绝——
 * 把权限设计渲染成红色报错，会让人去查一个并不存在的故障）。
 */

const mocks = vi.hoisted(() => ({
  getCooccurrence: vi.fn(),
  getShortageTags: vi.fn(),
}))

vi.mock('@/api/skills', () => ({
  getCooccurrence: mocks.getCooccurrence,
  getShortageTags: mocks.getShortageTags,
}))

vi.mock('@/router', () => ({
  default: { push: vi.fn(), replace: vi.fn(), currentRoute: { value: { path: '/', query: {} } } },
}))

/**
 * 2026-12-09 起页面挂了三张 ECharts 图（引用频次条形 / 分类构成饼图 / 同现条形）。
 * jsdom 没有 canvas 实现，真实 `echarts.init` 会在 zrender 里崩掉（`dpr` of null）；
 * 图表容器与这里锁的交互行为（下钻、排序、权限文案）无关，桩成透传壳。
 */
vi.mock('@/components/BaseChart.vue', () => ({
  default: {
    name: 'BaseChart',
    props: ['option', 'value', 'reason', 'emptyText', 'height'],
    template: '<div class="chart-card-stub" />',
  },
}))

import { useFilterStore } from '@/stores/filter'
import { useUserStore } from '@/stores/user'
import ShortageView from '@/views/ShortageView.vue'

let pinia: Pinia

function mountView() {
  return mount(ShortageView, { global: { plugins: [pinia] } })
}

function setRoles(roles: string[]) {
  useUserStore().setSession({ token: 't', roles, dataScope: 'ALL', userId: '7' }, 'tester')
}

beforeEach(() => {
  vi.clearAllMocks()
  sessionStorage.clear()
  pinia = createPinia()
  setActivePinia(pinia)
  setRoles(['DATA_ANALYST'])
  // 故意乱序返回：页面必须自己按 postCount 降序，而不是照抄后端顺序
  mocks.getShortageTags.mockResolvedValue({
    list: [
      { id: '45', name: 'Nginx', category: '工具', postCount: 5 },
      { id: '44', name: 'Elasticsearch', category: '工具', postCount: 10 },
    ],
    total: 2,
    page: 1,
    size: 100,
  })
  mocks.getCooccurrence.mockResolvedValue({
    tagId: '44',
    items: [{ tagId: '21', name: 'MySQL', count: 10, support: 1 }],
  })
})

describe('6.8.9 紧缺分析：清单排序与下钻时间窗', () => {
  it('清单按引用频次降序，点标签下钻时带默认区间的 from/to（AC-13）', async () => {
    const wrapper = mountView()
    await flushPromises()

    const drills = wrapper.findAll('button.btn-drill')
    expect(drills.map((b) => b.text())).toEqual(['Elasticsearch', 'Nginx'])

    await drills[0].trigger('click')
    await flushPromises()

    expect(mocks.getCooccurrence).toHaveBeenCalledTimes(1)
    const [tagId, params] = mocks.getCooccurrence.mock.calls[0]
    expect(tagId).toBe('44')
    // 曾经这里只有 { topN: 10 }
    expect(params.from).toBe('2026-01')
    expect(params.to).toBe('2026-12')
    expect(wrapper.text()).toContain('MySQL')
    wrapper.unmount()
  })

  it('没有时间窗时点标签不发请求，并说明原因（不发注定失败的请求）', async () => {
    setActivePinia(pinia)
    useFilterStore().setTimeRange(null, null)

    const wrapper = mountView()
    await flushPromises()
    await wrapper.find('button.btn-drill').trigger('click')
    await flushPromises()

    expect(mocks.getCooccurrence).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('时间窗必填')
    wrapper.unmount()
  })

  it('教师 403 显示「按 OI-18 待裁定」而不是纯报错，且不渲染原文线索区', async () => {
    setRoles(['TEACHER'])
    mocks.getShortageTags.mockRejectedValue(new Error('无权限（40301）'))

    const wrapper = mountView()
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('紧缺标签不可见')
    expect(text).toContain('OI-18')
    expect(text).not.toContain('原文线索')
    wrapper.unmount()
  })

  it('下钻面板不再渲染开发向「原文线索」说明，也不伪造直链（2026-12-09 用户裁决移除）', async () => {
    const wrapper = mountView()
    await flushPromises()
    await wrapper.find('button.btn-drill').trigger('click')
    await flushPromises()

    const text = wrapper.text()
    expect(text).not.toContain('原文线索')
    expect(text).not.toContain('originUrl')
    expect(wrapper.find('a[href^="http"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('清单为空时给出「依据不足」原因，不输出「不缺课」结论', async () => {
    mocks.getShortageTags.mockResolvedValue({ list: [], total: 0, page: 1, size: 100 })

    const wrapper = mountView()
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('没有产出紧缺清单')
    expect(text).toContain('不能据此得出本校不缺课的结论')
    wrapper.unmount()
  })

  it('清单超过一页时分页展示，序号沿用全局降序位置，翻页不重排', async () => {
    mocks.getShortageTags.mockResolvedValue({
      list: Array.from({ length: 23 }, (_, i) => ({
        id: String(i + 1),
        name: `标签${i + 1}`,
        category: '技能',
        postCount: 23 - i,
      })),
      total: '23',
      page: 1,
      size: 100,
    })

    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.findAll('button.btn-drill')).toHaveLength(10)
    expect(wrapper.findAll('.tag-rank').map((r) => r.text())).toEqual([
      '1', '2', '3', '4', '5', '6', '7', '8', '9', '10',
    ])
    expect(wrapper.text()).toContain('第 1/3 页')

    const next = wrapper.findAll('button.pager-btn').find((b) => b.text() === '下一页')
    expect(next).toBeTruthy()
    await next!.trigger('click')
    await flushPromises()

    expect(wrapper.findAll('button.btn-drill')[0].text()).toBe('标签11')
    expect(wrapper.findAll('.tag-rank')[0].text()).toBe('11')
    expect(wrapper.text()).toContain('第 2/3 页')
    wrapper.unmount()
  })

  it('点击行内非标签名区域也能下钻，且一次点击只发一次共现请求', async () => {
    const wrapper = mountView()
    await flushPromises()

    await wrapper.find('.tag-count').trigger('click')
    await flushPromises()

    expect(mocks.getCooccurrence).toHaveBeenCalledTimes(1)
    expect(mocks.getCooccurrence.mock.calls[0][0]).toBe('44')
    wrapper.unmount()
  })
})
