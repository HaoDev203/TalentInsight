import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { PendingTitleVO } from '@/types/api.generated'

/**
 * 6.7.1 待归一区前置交互测试（tasks 6.7.1 / plan 10.1；按用户裁决改写）。
 *
 * <p><b>与 tasks 表格里「批量 10 条断言接口调用 1 次」的旧判据不同</b>：后端契约里
 * 根本没有批量确认端点（plan 6.2 只有逐条 `POST /{id}/normalize`），
 * `api/governance.ts` 已把 `confirmNormalizeBatch` 登记为显式不可用。
 * 用户裁决「特别禁止 Promise.all 逐条伪装批量确认」，故这里断言的是
 * <b>批量入口缺失且点击后 0 次请求</b>，而不是造一个「1 次批量」的假象。
 *
 * <p>只测页面编排：建议/reason 原文、未确认态、批量不可用、单条确认与刷新、
 * 加载失败重试。api 全部替身，不发真实请求；通用组件不参与（本页用原生控件，
 * 键盘可达性由 `<button>` / `<input type=radio>` 本身保证）。
 */

// 工厂被 vitest 提升到文件顶部，不能引用顶层 const，原因串直接内联
vi.mock('@/api/governance', () => ({
  BATCH_CONFIRM_UNAVAILABLE:
    '后端未提供批量确认端点；请逐条调用 confirmNormalize / confirmTagMapping，不得用 Promise.all 伪装一次批量调用',
  listPendingTitles: vi.fn(),
  confirmNormalize: vi.fn(),
  confirmNormalizeBatch: vi.fn(),
  confirmTagMapping: vi.fn(),
  confirmTagMappingBatch: vi.fn(),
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

function page(list: PendingTitleVO[]) {
  return { list, total: String(list.length), page: 1, size: 20 }
}

function mountView() {
  return mount(NormalizeView, { global: { stubs: {} } })
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(api.listPendingTitles).mockResolvedValue(page([title(), SECOND_TITLE]))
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

  it('批量确认端点缺失：入口禁用、点击 0 请求，且未调用任何批量/逐条确认函数', async () => {
    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('后端未提供批量确认端点')
    expect(wrapper.text()).toContain('Promise.all')
    const batch = wrapper.find('.btn-batch')
    expect(batch.exists()).toBe(true)
    expect(batch.attributes('disabled')).toBeDefined()

    await batch.trigger('click')
    await flushPromises()

    // 首屏取队列是唯一一次请求；批量点击没有新增任何请求
    expect(api.listPendingTitles).toHaveBeenCalledTimes(1)
    expect(api.confirmNormalizeBatch).not.toHaveBeenCalled()
    expect(api.confirmNormalize).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('单条确认只调一次逐条端点并刷新队列；其它行仍是「待确认」', async () => {
    vi.mocked(api.listPendingTitles).mockResolvedValue(page([title(), SECOND_TITLE]))
    const wrapper = mountView()
    await flushPromises()

    await wrapper.findAll('.btn-confirm')[0].trigger('click')
    await flushPromises()

    expect(api.confirmNormalize).toHaveBeenCalledTimes(1)
    expect(api.confirmNormalize).toHaveBeenCalledWith('JT-1', {
      stdPositionId: 'SP-1',
      note: '',
    })
    // 确认后只刷新当前队列，不重置关键词/页码
    expect(api.listPendingTitles).toHaveBeenCalledTimes(2)
    expect(wrapper.find('[data-id="JT-1"] .badge--done').exists()).toBe(true)
    expect(wrapper.find('[data-id="JT-2"] .badge--pending').exists()).toBe(true)
    wrapper.unmount()
  })

  it('未确认状态：无建议的条目确认按钮禁用，页面不把未确认项写成已归一', async () => {
    vi.mocked(api.listPendingTitles).mockResolvedValue(
      page([title({ id: 'JT-9', rawName: '未知名岗位', suggestions: [] })]),
    )
    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.find('.btn-confirm').attributes('disabled')).toBeDefined()
    expect(wrapper.text()).toContain('待确认')
    expect(wrapper.text()).toContain('无建议')
    expect(wrapper.text()).not.toContain('已归一')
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
})
