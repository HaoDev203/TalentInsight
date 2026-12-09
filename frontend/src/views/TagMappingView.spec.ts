import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { CourseTagVO, TagSuggestionVO, UnmappedTagVO } from '@/types/api.generated'

/**
 * 6.7.5 / 6.7.6 标签映射前置交互测试（tasks v4.89；SCN-04、REQ-15/16、AC-54/55、BI-10）。
 *
 * <p><b>原设计闭环</b>：先维护课程标签基线 → 导入数据后发起 AI 辅助匹配 →
 * 符合的给建议、人工逐条确认才打标签 → 没匹配上的留「待定」。
 *
 * <p><b>与「自动打标」划清界限</b>：`suggestTagMappings` 只写建议列；
 * `mapped_to_id` 只在 `confirmTagMapping` 时写。低置信度建议不默认选中（ai-prompts §2.4），
 * 模型不可用的 reason 必须原文呈现，不能渲染成「无匹配」（BI-09）。
 *
 * <p><b>批量确认端点缺失</b>：页面不提供「批量采纳」按钮，也不以 `Promise.all` 包装逐条端点；
 * 2026-12-09 用户裁决把「端点缺失登记」说明一并移除，页面不再出现这段技术告示。
 * api 全部替身，不发真实请求。
 */

vi.mock('@/api/governance', () => ({
  listUnmappedTags: vi.fn(),
  confirmTagMapping: vi.fn(),
  listCourseTags: vi.fn(),
  createCourseTag: vi.fn(),
  disableCourseTag: vi.fn(),
  suggestTagMappings: vi.fn(),
}))

import * as api from '@/api/governance'
import TagMappingView from '@/views/TagMappingView.vue'

function tag(overrides: Partial<UnmappedTagVO> = {}): UnmappedTagVO {
  return {
    id: 'TG-1',
    name: 'SpringBoot2.x',
    category: '工具',
    postCount: 12,
    suggestedId: '',
    suggestedScore: 0,
    ...overrides,
  }
}

const NO_MATCH_TAG = tag({
  id: 'TG-2',
  name: '吃苦耐劳',
  category: '技能',
  postCount: 5,
})

const COURSE_TAGS: CourseTagVO[] = [
  { id: 'CT-1', name: 'Java 语言', category: '技能' },
  { id: 'CT-2', name: 'Spring 框架', category: '技能' },
  { id: 'CT-3', name: '容器化部署', category: '工具' },
]

function page(list: UnmappedTagVO[]) {
  return { list, total: String(list.length), page: 1, size: 20 }
}

function suggestion(overrides: Partial<TagSuggestionVO> = {}): TagSuggestionVO {
  return {
    tagId: 'TG-1',
    targetTagId: 'CT-2',
    confidence: 0.91,
    decision: 'suggest',
    reason: 'SpringBoot2.x 是 Spring 框架的具体版本写法',
    lowConfidence: false,
    ...overrides,
  }
}

function mountView() {
  return mount(TagMappingView, { global: { stubs: {} } })
}

function buttonByText(wrapper: ReturnType<typeof mountView>, text: string) {
  const found = wrapper.findAll('button').find((b) => b.text().includes(text))
  if (!found) throw new Error(`找不到按钮：${text}`)
  return found
}

function selectOf(wrapper: ReturnType<typeof mountView>, id: string) {
  return wrapper.find(`[data-id="${id}"] select`)
}

function confirmButtonOf(wrapper: ReturnType<typeof mountView>, id: string) {
  return wrapper.find(`[data-id="${id}"] .btn-confirm`)
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(api.listUnmappedTags).mockResolvedValue(page([tag(), NO_MATCH_TAG]))
  vi.mocked(api.listCourseTags).mockResolvedValue(COURSE_TAGS)
  vi.mocked(api.createCourseTag).mockResolvedValue({
    id: 'CT-9', name: 'Docker', category: '工具',
  })
  vi.mocked(api.disableCourseTag).mockResolvedValue(undefined)
  vi.mocked(api.confirmTagMapping).mockResolvedValue(undefined)
  vi.mocked(api.suggestTagMappings).mockResolvedValue({ suggestions: [], reason: '' })
})

afterEach(() => {
  vi.restoreAllMocks()
})

describe('6.7.5/6.7.6 标签映射（AI 建议 + 人工确认）', () => {
  it('课程标签按维度分组进下拉，每条待办都有可选目标；打开页面不自动调模型', async () => {
    const wrapper = mountView()
    await flushPromises()

    expect(api.listCourseTags).toHaveBeenCalledTimes(1)
    expect(api.suggestTagMappings).not.toHaveBeenCalled()
    // 每条待办各有自己的下拉，故按「单行」数分组，而不是全页 optgroup 总数
    expect(selectOf(wrapper, 'TG-1').findAll('optgroup')).toHaveLength(2)
    expect(selectOf(wrapper, 'TG-1').exists()).toBe(true)
    expect(selectOf(wrapper, 'TG-2').exists()).toBe(true)
    expect(wrapper.text()).toContain('Spring 框架')
    expect(wrapper.text()).toContain('待定：尚无 AI 建议')
  })

  it('课程标签加载失败：显式报错且确认按钮禁用（不吞错）', async () => {
    vi.mocked(api.listCourseTags).mockRejectedValue(new Error('timeout-ct'))
    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('课程标签加载失败：timeout-ct')
    expect(confirmButtonOf(wrapper, 'TG-1').attributes('disabled')).toBeDefined()
    expect(api.confirmTagMapping).not.toHaveBeenCalled()
  })

  it('基线为空：说明没有可选目标，确认按钮禁用', async () => {
    vi.mocked(api.listCourseTags).mockResolvedValue([])
    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('基线为空')
    expect(confirmButtonOf(wrapper, 'TG-1').attributes('disabled')).toBeDefined()
  })

  it('新建课程标签：成功后加入全集；同名 40901 原文展示不吞错', async () => {
    const wrapper = mountView()
    await flushPromises()

    // 新建入口收敛为弹窗：先点「新建标签」掀开弹层，再填表提交
    await buttonByText(wrapper, '新建标签').trigger('click')
    await wrapper.find('input[aria-label="新建课程标签名称"]').setValue('Docker')
    await buttonByText(wrapper, '创建').trigger('click')
    await flushPromises()

    expect(api.createCourseTag).toHaveBeenCalledWith({ name: 'Docker', category: '技能' })
    expect(wrapper.text()).toContain('Docker')

    vi.mocked(api.createCourseTag).mockRejectedValue(new Error('同名技能标签已存在（UK-27）'))
    await buttonByText(wrapper, '新建标签').trigger('click')
    await wrapper.find('input[aria-label="新建课程标签名称"]').setValue('Docker')
    await buttonByText(wrapper, '创建').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('同名技能标签已存在（UK-27）')
  })

  it('停用课程标签需二次确认：× 只进入确认态，点「确认停用」才调端点并从下拉移除', async () => {
    const wrapper = mountView()
    await flushPromises()

    // 第一次点击只进入确认态，不发请求
    await wrapper.find('[aria-label="停用 Java 语言"]').trigger('click')
    await flushPromises()
    expect(api.disableCourseTag).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('确认停用')
    expect(wrapper.text()).toContain('取消')

    // 确认后才真正停用
    await wrapper.find('.chip-confirm').trigger('click')
    await flushPromises()

    expect(api.disableCourseTag).toHaveBeenCalledTimes(1)
    expect(api.disableCourseTag).toHaveBeenCalledWith('CT-1')
    expect(wrapper.text()).not.toContain('Java 语言')
  })

  it('停用确认态可取消：取消后不发请求、chip 还原', async () => {
    const wrapper = mountView()
    await flushPromises()

    await wrapper.find('[aria-label="停用 Java 语言"]').trigger('click')
    await wrapper.find('.chip-cancel').trigger('click')
    await flushPromises()

    expect(api.disableCourseTag).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('Java 语言')
    expect(wrapper.find('[aria-label="停用 Java 语言"]').exists()).toBe(true)
    wrapper.unmount()
  })

  it('AI 建议 reason 原文展示；高置信度默认选中，确认走逐条端点', async () => {
    vi.mocked(api.suggestTagMappings).mockResolvedValue({
      suggestions: [suggestion(), suggestion({ tagId: 'TG-2', targetTagId: '', confidence: 0, decision: 'not_a_skill', reason: '不是技能词', lowConfidence: true })],
      reason: '',
    })
    const wrapper = mountView()
    await flushPromises()

    await buttonByText(wrapper, 'AI 辅助匹配').trigger('click')
    await flushPromises()

    expect(api.suggestTagMappings).toHaveBeenCalledTimes(1)
    expect(wrapper.text()).toContain('SpringBoot2.x 是 Spring 框架的具体版本写法')
    expect(wrapper.text()).toContain('不是技能词')
    expect((selectOf(wrapper, 'TG-1').element as HTMLSelectElement).value).toBe('CT-2')
    expect(wrapper.text()).toContain('已建议未确认')

    await confirmButtonOf(wrapper, 'TG-1').trigger('click')
    await flushPromises()
    expect(api.confirmTagMapping).toHaveBeenCalledWith('TG-1', { targetTagId: 'CT-2' })
  })

  it('低置信度建议只展示、不默认选中（ai-prompts §2.4）', async () => {
    vi.mocked(api.suggestTagMappings).mockResolvedValue({
      suggestions: [suggestion({ confidence: 0.42, reason: '拿不准，仅词面相近', lowConfidence: true })],
      reason: '',
    })
    const wrapper = mountView()
    await flushPromises()

    await buttonByText(wrapper, 'AI 辅助匹配').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('拿不准，仅词面相近')
    expect(wrapper.text()).toContain('低置信度')
    expect((selectOf(wrapper, 'TG-1').element as HTMLSelectElement).value).toBe('')
    expect(confirmButtonOf(wrapper, 'TG-1').attributes('disabled')).toBeDefined()
  })

  it('无建议条目：待定原文，人工指定后按钮启用并确认（D-11 的人工校正路径）', async () => {
    const wrapper = mountView()
    await flushPromises()

    expect(wrapper.text()).toContain('待定')
    expect(confirmButtonOf(wrapper, 'TG-2').attributes('disabled')).toBeDefined()

    await selectOf(wrapper, 'TG-2').setValue('CT-3')
    await flushPromises()
    expect(confirmButtonOf(wrapper, 'TG-2').attributes('disabled')).toBeUndefined()

    await confirmButtonOf(wrapper, 'TG-2').trigger('click')
    await flushPromises()
    expect(api.confirmTagMapping).toHaveBeenCalledWith('TG-2', { targetTagId: 'CT-3' })
  })

  it('模型不可用：reason 显式呈现，不写成「无匹配」', async () => {
    vi.mocked(api.suggestTagMappings).mockResolvedValue({
      suggestions: [],
      reason: '模型不可用：timeout-t2',
    })
    const wrapper = mountView()
    await flushPromises()

    await buttonByText(wrapper, 'AI 辅助匹配').trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('模型未给出结论：模型不可用：timeout-t2')
    expect(wrapper.text()).not.toContain('AI 判为无匹配')
  })

  it('批量确认端点缺失：页面无批量采纳按钮，且不伪装 Promise.all', async () => {
    const wrapper = mountView()
    await flushPromises()

    // 后端没有批量端点，前端不再保留「端点缺失登记」说明（用户裁决 2026-12-09）
    expect(wrapper.text()).not.toContain('后端未提供批量确认端点')
    expect(wrapper.text()).not.toContain('Promise.all')
    expect(
      wrapper.findAll('button').some((b) => b.text().includes('批量采纳')),
    ).toBe(false)
    expect(api.confirmTagMapping).not.toHaveBeenCalled()
  })
})
