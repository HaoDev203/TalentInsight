import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { PendingTitleVO, StandardPositionVO } from '@/types/api.generated'

/**
 * 6.7.1 待归一区前置交互测试（tasks 6.7.1 / 6.7.2 / 4.3.7 / plan 10.1；按用户裁决改写）。
 *
 * <p><b>与 tasks 表格里「批量 10 条断言接口调用 1 次」的旧判据不同</b>：后端契约里
 * 根本没有批量确认端点（plan 6.2 只有逐条 `POST /{id}/normalize`）。
 * 用户裁决「特别禁止 Promise.all 逐条伪装批量确认」，且 2026-12-09 裁决把
 * 「端点缺失登记」整块从前端移除，故这里断言的是<b>页面不提供批量入口、
 * 也不发出任何确认请求</b>，而不是造一个「1 次批量」的假象。
 *
 * <p><b>v4.88（A 档）新增判据</b>：待归一区此前只有「建议」一个触点，建议为空时
 * 页面不渲染任何可选项，`selection` 永远为空、按钮永远禁用——28 条待归一一条也确认不了。
 * 现在每条都必须有「标准岗位」下拉（数据来自 `GET /governance/std-positions` 的启用全集），
 * 建议只是默认值、不是唯一选项；无自动建议的条目人工照选照确认（D-11）。
 *
 * <p>只测页面编排：建议/reason 原文、下拉全集与分组、默认建议、人工改选、未确认态、
 * 批量入口缺失、单条确认与刷新、两路加载失败重试。api 全部替身，不发真实请求。
 */

vi.mock('@/api/governance', () => ({
  listPendingTitles: vi.fn(),
  listStandardPositions: vi.fn(),
  confirmNormalize: vi.fn(),
  confirmTagMapping: vi.fn(),
}))

import * as api from '@/api/governance'
import NormalizeView from '@/views/NormalizeView.vue'

function title(overrides: Partial<PendingTitleVO> = {}): PendingTitleVO {
  return {
    id: 'JT-1',
    rawName: 'JAVA 开发',
    suggestionReason: '出现频次 12，来自 3 个采集渠道',
    suggestions: [
      {
        stdPositionId: 'SP-1',
        positionName: 'Java 后端工程师',
        score: 0.92,
        reason: '简历文本命中「Java / Spring」且与历史归一一致',
      },
      {
        stdPositionId: 'SP-2',
        positionName: '软件开发工程师',
        score: 0.61,
        reason: '仅命中「开发」通用词，未命中具体技术栈',
      },
    ],
    ...overrides,
  }
}

const SECOND_TITLE = title({
  id: 'JT-2',
  rawName: '数据分析师',
  suggestionReason: '出现频次 5，与标准岗位同名',
  suggestions: [
    { stdPositionId: 'SP-3', positionName: '数据分析师', score: 0.88, reason: '岗位名与标准岗位逐字一致' },
  ],
})

/** 下拉全集：三个分类，且含一个「任何建议都没提到」的岗位，用于人工指定路径。 */
const POSITIONS: StandardPositionVO[] = [
  { id: 'SP-1', name: 'Java 后端工程师', category: '软件研发' },
  { id: 'SP-2', name: '软件开发工程师', category: '软件研发' },
  { id: 'SP-3', name: '数据分析师', category: '数据与 AI' },
  { id: 'SP-4', name: '运维工程师', category: '测试运维' },
]

function page(list: PendingTitleVO[]) {
  return { list, total: String(list.length), page: 1, size: 20 }
}

function mountView() {
  return mount(NormalizeView, { global: { stubs: {} } })
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(api.listPendingTitles).mockResolvedValue(page([title(), SECOND_TITLE]))
  vi.mocked(api.listStandardPositions).mockResolvedValue(POSITIONS)
  vi.mocked(api.confirmNormalize).mockResolvedValue({ normalizedAt: '2026-12-02T10:00:00' })
})

afterEach(() => {
  vi.restoreAllMocks()
})

describe('6.7.1 NormalizeView 前置交互测试', () => {
  it('渲染建议与 reason 原文，队列依据来自 VO；未确认项只标「待确认」', async () => {
    const wrapper = mountView()
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('JAVA 开发')
    expect(text).toContain('Java 后端工程师')
    expect(text).toContain('软件开发工程师')
    // 理由必须原样来自 reason / suggestionReason 字段，不是前端拼的命中依据
    expect(text).toContain('简历文本命中「Java / Spring」且与历史归一一致')
    expect(text).toContain('仅命中「开发」通用词，未命中具体技术栈')
    expect(text).toContain('出现频次 12，来自 3 个采集渠道')
    expect(text).toContain('岗位名与标准岗位逐字一致')

    expect(wrapper.findAll('.badge--pending')).toHaveLength(2)
    expect(text).not.toContain('已归一')
    expect(text).not.toContain('已确认')
    expect(api.confirmNormalize).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('批量确认端点缺失：页面不提供批量入口，且未调用任何确认函数', async () => {
    const wrapper = mountView()
    await flushPromises()

    // 后端没有批量端点，前端不再保留「端点缺失登记」说明与禁用按钮（用户裁决 2026-12-09）
    expect(wrapper.find('.btn-batch').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('后端未提供批量确认端点')
    expect(wrapper.text()).not.toContain('批量确认（不可用）')
    expect(wrapper.text()).not.toContain('Promise.all')

    // 首屏只取队列 + 岗位全集各一次；没有任何确认请求
    expect(api.listPendingTitles).toHaveBeenCalledTimes(1)
    expect(api.listStandardPositions).toHaveBeenCalledTimes(1)
    expect(api.confirmNormalize).not.toHaveBeenCalled()
    expect(api.confirmTagMapping).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('卡片只留入口按钮；弹层内才有标准岗位下拉：全集分组、含建议之外的岗位、建议为默认值', async () => {
    const wrapper = mountView()
    await flushPromises()

    expect(api.listStandardPositions).toHaveBeenCalledTimes(1)
    // 卡片上不再平铺下拉：裸露控件全部收进弹层
    expect(wrapper.findAll('.position-select')).toHaveLength(0)
    expect(wrapper.findAll('.btn-open-dialog')).toHaveLength(2)

    await wrapper.find('[data-id="JT-1"] .btn-open-dialog').trigger('click')
    await flushPromises()

    const select = wrapper.find('.position-select')
    expect(select.exists()).toBe(true)
    expect(select.findAll('optgroup').map((g) => g.attributes('label'))).toEqual([
      '软件研发',
      '数据与 AI',
      '测试运维',
    ])
    // 下拉里必须包含建议之外的岗位，否则「改选」无从谈起
    expect(select.findAll('option').map((o) => o.attributes('value'))).toContain('SP-4')
    expect(select.findAll('option').map((o) => o.text())).toContain('运维工程师')
    // 有建议时默认选中首位建议，但 select 仍可改
    expect((select.element as HTMLSelectElement).value).toBe('SP-1')
    expect(wrapper.text()).toContain('建议只是默认值')
    wrapper.unmount()
  })

  it('弹层内确认只调一次逐条端点并刷新队列；取消则不发请求、不留半选状态', async () => {
    vi.mocked(api.listPendingTitles).mockResolvedValue(page([title(), SECOND_TITLE]))
    const wrapper = mountView()
    await flushPromises()

    // 取消路径：改选 + 备注后取消，不产生任何请求，卡片摘要仍是默认建议（不泄漏弹窗内改选）
    await wrapper.find('[data-id="JT-1"] .btn-open-dialog').trigger('click')
    await wrapper.find('.position-select').setValue('SP-4')
    await wrapper.find('[aria-label="确认备注 JT-1"]').setValue('取消测试')
    await wrapper.find('.btn-cancel').trigger('click')
    await flushPromises()
    expect(api.confirmNormalize).not.toHaveBeenCalled()
    // selection 一直预填默认建议（「建议只是默认值」），摘要不变
    expect(wrapper.text()).toContain('拟归一：Java 后端工程师')
    expect(wrapper.text()).not.toContain('拟归一：运维工程师')
    expect(api.listPendingTitles).toHaveBeenCalledTimes(1)

    // 确认路径：重新打开（局部状态已丢弃，回到默认建议）→ 确认
    await wrapper.find('[data-id="JT-1"] .btn-open-dialog').trigger('click')
    expect((wrapper.find('.position-select').element as HTMLSelectElement).value).toBe('SP-1')
    await wrapper.find('.btn-confirm').trigger('click')
    await flushPromises()

    expect(api.confirmNormalize).toHaveBeenCalledTimes(1)
    expect(api.confirmNormalize).toHaveBeenCalledWith('JT-1', {
      stdPositionId: 'SP-1',
      note: '',
    })
    // 确认后只刷新当前队列，不重置关键词/页码，也不重复拉岗位全集
    expect(api.listPendingTitles).toHaveBeenCalledTimes(2)
    expect(api.listStandardPositions).toHaveBeenCalledTimes(1)
    expect(wrapper.find('[data-id="JT-1"] .badge--done').exists()).toBe(true)
    expect(wrapper.find('[data-id="JT-2"] .badge--pending').exists()).toBe(true)
    wrapper.unmount()
  })

  it('弹层内改选非建议岗位：确认回传人工选择的 id', async () => {
    const wrapper = mountView()
    await flushPromises()

    await wrapper.find('[data-id="JT-1"] .btn-open-dialog').trigger('click')
    await wrapper.find('.position-select').setValue('SP-4')
    await wrapper.find('.btn-confirm').trigger('click')
    await flushPromises()

    expect(api.confirmNormalize).toHaveBeenCalledWith('JT-1', {
      stdPositionId: 'SP-4',
      note: '',
    })
    wrapper.unmount()
  })

  it('无自动建议的条目：弹层下拉仍可用，人工选中后确认启用；未选时确认禁用', async () => {
    vi.mocked(api.listPendingTitles).mockResolvedValue(
      page([title({ id: 'JT-9', rawName: '未知名岗位', suggestions: [] })]),
    )
    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('无建议')
    expect(wrapper.text()).toContain('待确认')
    expect(wrapper.text()).not.toContain('已归一')

    await wrapper.find('.btn-open-dialog').trigger('click')
    expect(wrapper.find('.btn-confirm').attributes('disabled')).toBeDefined()

    await wrapper.find('.position-select').setValue('SP-4')
    expect(wrapper.find('.btn-confirm').attributes('disabled')).toBeUndefined()

    await wrapper.find('.btn-confirm').trigger('click')
    await flushPromises()

    expect(api.confirmNormalize).toHaveBeenCalledWith('JT-9', {
      stdPositionId: 'SP-4',
      note: '',
    })
    wrapper.unmount()
  })

  it('标准岗位全集加载失败：卡片入口按钮禁用（弹层开不了）；重试后弹层下拉可用且确认启用', async () => {
    vi.mocked(api.listStandardPositions)
      .mockRejectedValueOnce(new Error('标准岗位服务不可达'))
      .mockResolvedValueOnce(POSITIONS)
    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('标准岗位服务不可达')
    expect(wrapper.findAll('.btn-open-dialog').every((b) => b.attributes('disabled') !== undefined)).toBe(true)

    await wrapper.find('.btn-position-retry').trigger('click')
    await flushPromises()

    expect(api.listStandardPositions).toHaveBeenCalledTimes(2)
    expect(wrapper.text()).not.toContain('标准岗位服务不可达')

    await wrapper.find('[data-id="JT-1"] .btn-open-dialog').trigger('click')
    expect(wrapper.find('.position-select option[value="SP-4"]').exists()).toBe(true)
    expect(wrapper.find('.btn-confirm').attributes('disabled')).toBeUndefined()
    wrapper.unmount()
  })

  it('加载失败显示原因并可重试，重试后渲染队列', async () => {
    vi.mocked(api.listPendingTitles)
      .mockRejectedValueOnce(new Error('待归一队列服务不可达'))
      .mockResolvedValueOnce(page([title()]))
    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('待归一队列服务不可达')
    await wrapper.find('.btn-link').trigger('click')
    await flushPromises()

    expect(api.listPendingTitles).toHaveBeenCalledTimes(2)
    expect(wrapper.text()).toContain('JAVA 开发')
    expect(wrapper.find('.badge--pending').exists()).toBe(true)
    wrapper.unmount()
  })

  it('分页器显示总页数与总数；切换每页条数回到第 1 页并按新 size 重新请求', async () => {
    // 33 条但本页只回 2 条：验证「第 1 / 4 页」的分母来自 total 而不是本页行数
    vi.mocked(api.listPendingTitles).mockResolvedValue({
      list: [title(), SECOND_TITLE],
      total: '33',
      page: 1,
      size: 10,
    })
    const wrapper = mountView()
    await flushPromises()

    const info = wrapper.find('.pager-info')
    expect(info.exists()).toBe(true)
    expect(info.text()).toContain('第 1 / 4 页')
    expect(info.text()).toContain('共 33 条')

    await wrapper.find('.pager-size-select').setValue('50')
    await flushPromises()

    // 换每页条数后当前页码可能越界，必须回到第 1 页再请求
    expect(api.listPendingTitles).toHaveBeenLastCalledWith(
      expect.objectContaining({ page: 1, size: 50 }),
      expect.anything(),
    )
    expect(wrapper.find('.pager-info').text()).toContain('第 1 / 1 页')
    wrapper.unmount()
  })
})
