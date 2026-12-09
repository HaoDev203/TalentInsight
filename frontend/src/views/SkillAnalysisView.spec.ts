import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia, type Pinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * 6.8.9 技能分析页交互测试（tasks 6.8.2/6.8.6/6.8.9；AC-13、AC-58、OI-18）。
 *
 * <p><b>这里要锁死的是一个曾经长期存在的缺陷</b>：页面只传 `topN`、不带 `from`/`to`，
 * 后端 `AnalysisFilters.month` 按 AC-13 抛 40001，于是「查询同现」每次必红字——
 * 而页面渲染完全正常，加上本页此前零用例，缺陷一直没被发现。
 *
 * <p>因此断言的重点不是「表格有几行」，而是**请求参数里必须有时间窗**，
 * 以及**没有时间窗时按钮禁用、不发注定失败的请求**。另锁两条负向路径：
 * 下拉列表 403 必须可见（原来静默）、教师态给出 OI-18 说明而非纯报错。
 */

const mocks = vi.hoisted(() => ({
  getCooccurrence: vi.fn(),
  getShortageTags: vi.fn(),
}))

vi.mock('@/api/skills', () => ({
  getCooccurrence: mocks.getCooccurrence,
  getShortageTags: mocks.getShortageTags,
}))

/**
 * `@/api/request` 顶层 `import router from '@/router'`（只用于 401 跳登录）。
 * 不打这个桩，`@/router/index.ts` 会真跑 `createRouter` 并把全部视图一并加载。
 */
vi.mock('@/router', () => ({
  default: { push: vi.fn(), replace: vi.fn(), currentRoute: { value: { path: '/', query: {} } } },
}))

import { useFilterStore } from '@/stores/filter'
import { useUserStore } from '@/stores/user'
import SkillAnalysisView from '@/views/SkillAnalysisView.vue'

let pinia: Pinia

function mountView() {
  return mount(SkillAnalysisView, { global: { plugins: [pinia] } })
}

function setRoles(roles: string[]) {
  useUserStore().setSession({ token: 't', roles, dataScope: 'ALL', userId: '7' }, 'tester')
}

/** 在输入框填 tagId 并点查询。 */
async function query(wrapper: ReturnType<typeof mountView>, tagId = '44') {
  const input = wrapper.find('input[type="text"]')
  await input.setValue(tagId)
  await wrapper.find('button.btn-primary').trigger('click')
  await flushPromises()
}

beforeEach(() => {
  vi.clearAllMocks()
  sessionStorage.clear()
  pinia = createPinia()
  setActivePinia(pinia)
  setRoles(['DATA_ANALYST'])
  mocks.getShortageTags.mockResolvedValue({
    list: [{ id: '44', name: 'Elasticsearch', category: '工具', postCount: 10 }],
    total: 1,
    page: 1,
    size: 100,
  })
  mocks.getCooccurrence.mockResolvedValue({
    tagId: '44',
    items: [{ tagId: '21', name: 'MySQL', count: 10, support: 1 }],
  })
})

describe('6.8.9 技能分析：请求必须带时间窗（AC-13）', () => {
  it('首屏不自动查询；查一次要带默认区间（近 12 个自然月）的 from/to', async () => {
    const wrapper = mountView()
    await flushPromises()

    // 首屏只拉下拉选项，不自动发共现请求
    expect(mocks.getCooccurrence).not.toHaveBeenCalled()

    await query(wrapper)

    expect(mocks.getCooccurrence).toHaveBeenCalledTimes(1)
    const [tagId, params] = mocks.getCooccurrence.mock.calls[0]
    expect(tagId).toBe('44')
    // 曾经这里只有 { topN } —— 后端必回 40001
    expect(params.from).toBe('2026-01')
    expect(params.to).toBe('2026-12')
    expect(wrapper.text()).toContain('MySQL')
    wrapper.unmount()
  })

  it('结果标题优先用标签名，手填未在列表里的 id 才退回裸 id', async () => {
    const wrapper = mountView()
    await flushPromises()

    await query(wrapper, '44')
    // 44 在下拉数据里 → 显示名字（带 id 便于对账），不显示「技能 44」这种裸 id
    expect(wrapper.find('.result-head').text()).toContain('Elasticsearch')
    expect(wrapper.find('.result-head').text()).toContain('id 44')

    // 999 不在下拉页里（下拉最多一页）→ 不能凭空编一个名字
    await query(wrapper, '999')
    const head = wrapper.find('.result-head').text()
    expect(head).toContain('id 999')
    expect(head).not.toContain('Elasticsearch')
    wrapper.unmount()
  })

  it('清空时间窗后按钮禁用，且不发注定失败的请求（不再撞 40001）', async () => {
    const wrapper = mountView()
    await flushPromises()
    const input = wrapper.find('input[type="text"]')
    await input.setValue('44')

    setActivePinia(pinia)
    useFilterStore().setTimeRange(null, null)
    await flushPromises()

    const button = wrapper.find('button.btn-primary')
    expect(button.attributes('disabled')).toBeDefined()
    await button.trigger('click')
    await flushPromises()

    expect(mocks.getCooccurrence).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('时间窗必填')
    wrapper.unmount()
  })

  it('支持度按比例换算成百分数，不当成 0~100 的原始值再乘一次', async () => {
    mocks.getCooccurrence.mockResolvedValue({
      tagId: '44',
      items: [
        { tagId: '21', name: 'MySQL', count: 8, support: 0.4 },
        { tagId: '23', name: 'SQL', count: 10, support: 1 },
      ],
    })
    const wrapper = mountView()
    await flushPromises()
    await query(wrapper)

    const text = wrapper.text()
    expect(text).toContain('40%')
    expect(text).toContain('100%')
    wrapper.unmount()
  })

  it('下拉列表 403 必须显示出来（原来静默为空，用户以为没有可选标签）', async () => {
    setRoles(['TEACHER'])
    mocks.getShortageTags.mockRejectedValue(new Error('无权限（40301）'))

    const wrapper = mountView()
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('未映射标签列表不可用')
    expect(text).toContain('OI-18')
    // 教师仍可手填 id 查询（共现白名单含 TEACHER）
    await query(wrapper)
    expect(mocks.getCooccurrence).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('分母为零时给出不可计算原因，不渲染 0% 冒充结论（AC-17）', async () => {
    mocks.getCooccurrence.mockResolvedValue({ tagId: '44', items: [] })
    const wrapper = mountView()
    await flushPromises()
    await query(wrapper)

    expect(wrapper.text()).toContain('支持度分母为零')
    expect(wrapper.text()).not.toContain('0%')
    wrapper.unmount()
  })

  it('没有 N×N 矩阵：页面上不出现行列堆叠的表头组合（D-31）', async () => {
    const wrapper = mountView()
    await flushPromises()
    await query(wrapper)

    const headers = wrapper.findAll('th').map((th) => th.text())
    expect(headers).toEqual(['序', '同现技能', '标签 id', '共现次数', '支持度'])
    wrapper.unmount()
  })
})
