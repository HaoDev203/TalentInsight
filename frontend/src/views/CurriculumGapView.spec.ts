import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia, type Pinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { CurriculumGapVO, GapDirectionVO } from '@/types/api.generated'

/**
 * 6.9.10 课程缺口分析交互测试（tasks 6.9.10；AC-33/34/35、AC-65/66）。
 *
 * <p><b>为什么必须用假定时器</b>：等待态是「提交 → 每 2 秒轮询 → 终态取结果」，
 * 真实 `setTimeout` 会让每个用例真等 2 秒，套件越跑越慢，还可能在慢机上偶发失败。
 * 这里用 `advanceTimersByTimeAsync` 精确推进，用轮询次数断言「终态后不再请求」。
 *
 * <p>覆盖：等待态（进度 + 已用秒数）、正常 / 依据不足 / 分析不可用三态、重试、
 * 取消后不再轮询、任务失效（404）给「重新发起」、`?task=` 续看不重复提交、教师字段边界。
 */

const mocks = vi.hoisted(() => ({
  push: vi.fn(),
  replace: vi.fn(),
  route: { path: '/resource/curriculum-gap', query: {} as Record<string, string> },
}))

vi.mock('@/api/gap', () => ({
  GAP_TASK_KIND: 'CURRICULUM_GAP',
  submitGapTask: vi.fn(),
  getGapTask: vi.fn(),
  getGapTaskResult: vi.fn(),
}))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: mocks.push, replace: mocks.replace }),
  useRoute: () => mocks.route,
}))

/**
 * `@/api/request` 顶层 `import router from '@/router'`（只用于 401 跳登录）。
 * 不打这个桩，`@/router/index.ts` 会真跑 `createRouter`，并把 20 个视图一并加载；
 * 而上面已把 `vue-router` 换成了只有两个钩子的假模块，于是报
 * 「No "createRouter" export is defined on the "vue-router" mock」。
 * 这里只关心 40401 的分支，路由实例本身无用，给个空壳即可。
 */
vi.mock('@/router', () => ({
  default: { push: vi.fn(), replace: vi.fn(), currentRoute: { value: { path: '/', query: {} } } },
}))

import { getGapTask, getGapTaskResult, submitGapTask, type GapTaskVO } from '@/api/gap'
import { BusinessError, CODE } from '@/api/request'
import { useGapStore } from '@/stores/gap'
import { useUserStore } from '@/stores/user'
import CurriculumGapView from '@/views/CurriculumGapView.vue'

const BASIS = { hotTagCount: 5, shortageTagCount: 3, coveredTagCount: 2 }

const NORMAL_GAPS: GapDirectionVO[] = [
  {
    title: '数据治理方向',
    tagIds: ['101', '102', '103'],
    postCount: '128',
    enterpriseCount: '12',
    partiallyCoveredCourses: ['数据工程导论'],
    reason: '',
  },
  {
    title: '云原生方向',
    tagIds: ['201'],
    postCount: '64',
    enterpriseCount: '8',
    partiallyCoveredCourses: [],
    reason: '',
  },
]

function vo(status: string, reason = '', gaps: GapDirectionVO[] = []): CurriculumGapVO {
  return { status, reason, gaps, basis: BASIS }
}

function task(status = 'RUNNING', overrides: Partial<GapTaskVO> = {}): GapTaskVO {
  return {
    taskId: 'T-1',
    status,
    total: 1,
    success: status === 'SUCCESS' ? 1 : 0,
    failed: 0,
    progress: status === 'SUCCESS' ? 1 : 0,
    reason: null,
    ...overrides,
  }
}

const INSUFFICIENT_REASON = '课程标签基线为空（OI-13），且筛选范围内热度标签仅 2 个'
const UNAVAILABLE_REASON = 'AI 服务超时：模型网关 504（traceId abc123）'

let pinia: Pinia

function mountView() {
  return mount(CurriculumGapView, { global: { plugins: [pinia] } })
}

/** 推进一次轮询并等微任务落定。 */
async function tick(ms = 2000) {
  await flushPromises()
  await vi.advanceTimersByTimeAsync(ms)
  await flushPromises()
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.useFakeTimers()
  sessionStorage.clear()
  mocks.route.query = {}
  pinia = createPinia()
  setActivePinia(pinia)

  vi.mocked(submitGapTask).mockResolvedValue(task('QUEUED', { taskId: 'T-1' }))
  vi.mocked(getGapTask).mockResolvedValue(task('SUCCESS'))
  vi.mocked(getGapTaskResult).mockResolvedValue(vo('正常', '', NORMAL_GAPS))
})

afterEach(() => {
  vi.useRealTimers()
})

describe('6.9.10 CurriculumGapView 异步任务与三态', () => {
  it('等待态：先显示进度与已用秒数，轮询到终态后渲染缺口卡', async () => {
    const wrapper = mountView()
    await flushPromises()

    // 提交后立刻进入等待态，而不是空白页
    const waiting = wrapper.find('[data-state="waiting"]')
    expect(waiting.exists()).toBe(true)
    expect(waiting.text()).toContain('模型正在后台分析')
    expect(waiting.text()).toContain('已用')
    expect(waiting.find('[data-progress]').exists()).toBe(true)
    expect(waiting.text()).toContain('可以离开本页')

    await tick()

    expect(wrapper.find('[data-state="waiting"]').exists()).toBe(false)
    expect(wrapper.findAll('.gap-card')).toHaveLength(2)
    expect(wrapper.text()).toContain('结论状态：正常')
    expect(vi.mocked(submitGapTask)).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('正常态：缺口卡显示依据标签数与支撑岗位数，且没有审批按钮', async () => {
    const wrapper = mountView()
    await tick()

    const text = wrapper.text()
    expect(wrapper.find('[data-basis-tags]').text()).toContain('3 个')
    expect(text).toContain('支撑岗位数')
    expect(text).toContain('128')
    expect(text).toContain('支撑企业数')
    expect(text).toContain('12')
    expect(wrapper.find('[data-basis-summary]').text()).toContain('热度 5')
    expect(wrapper.find('[data-basis-summary]').text()).toContain('紧缺 3')
    expect(wrapper.find('[data-basis-summary]').text()).toContain('已覆盖标签 2')

    // 缺口结论不是审批对象：页内不放确认 / 审批类按钮
    expect(text).not.toContain('确认')
    expect(text).not.toContain('审批')
    expect(wrapper.find('.btn-approve').exists()).toBe(false)
    expect(wrapper.find('.btn-confirm').exists()).toBe(false)
    wrapper.unmount()
  })

  it('正常态：点依据标签可下钻；跳建议带上缺口标题', async () => {
    const wrapper = mountView()
    await tick()

    await wrapper.findAll('.tag-drill')[0].trigger('click')
    await flushPromises()
    expect(wrapper.find('.drill').exists()).toBe(true)
    expect(wrapper.text()).toContain('下钻：标签 101')

    await wrapper.findAll('.btn-suggest')[0].trigger('click')
    await flushPromises()
    expect(mocks.push).toHaveBeenCalledWith({
      path: '/resource/course-suggestions',
      query: { title: '数据治理方向' },
    })
    wrapper.unmount()
  })

  it('依据不足：渲染 reason 原文，不显示「无缺口 / 暂无数据」，不渲染卡片', async () => {
    vi.mocked(getGapTaskResult).mockResolvedValue(vo('依据不足', INSUFFICIENT_REASON))
    const wrapper = mountView()
    await tick()

    expect(wrapper.find('[data-state="insufficient"]').exists()).toBe(true)
    expect(wrapper.find('[data-reason]').text()).toBe(INSUFFICIENT_REASON)
    expect(wrapper.text()).not.toContain('无缺口')
    expect(wrapper.text()).not.toContain('暂无数据')
    expect(wrapper.findAll('.gap-card')).toHaveLength(0)
    expect(wrapper.find('[data-basis-summary]').text()).toContain('热度标签 5')
    expect(wrapper.find('.btn-retry').exists()).toBe(true)
    wrapper.unmount()
  })

  it('分析不可用：渲染原因原文与重试；重试是重新提交一个新任务，不回退为空清单', async () => {
    vi.mocked(getGapTaskResult).mockResolvedValue(vo('分析不可用', UNAVAILABLE_REASON))
    const wrapper = mountView()
    await tick()

    expect(wrapper.find('[data-state="unavailable"]').exists()).toBe(true)
    expect(wrapper.find('[data-reason]').text()).toBe(UNAVAILABLE_REASON)
    expect(wrapper.text()).not.toContain('无缺口')
    expect(wrapper.findAll('.gap-card')).toHaveLength(0)

    const before = vi.mocked(submitGapTask).mock.calls.length
    await wrapper.find('.btn-retry').trigger('click')
    await flushPromises()
    expect(vi.mocked(submitGapTask).mock.calls.length).toBe(before + 1)
    wrapper.unmount()
  })

  it('任务执行失败（FAILED）：显示服务端原因，不落任何结论', async () => {
    vi.mocked(getGapTask).mockResolvedValue(task('FAILED', { reason: 'IllegalStateException：未配置 ti.llm.model' }))
    const wrapper = mountView()
    await tick()

    const store = useGapStore()
    expect(wrapper.text()).toContain('未配置 ti.llm.model')
    expect(store.conclusion).toBeNull()
    expect(store.result).toBeNull()
    wrapper.unmount()
  })

  it('任务失效（40401）：提示「请重新发起」，不无限转圈、不读成「无缺口」', async () => {
    vi.mocked(getGapTask).mockRejectedValue(
      new BusinessError({
        code: CODE.NOT_FOUND,
        message: '任务已失效（服务已重启或超过保留时长），请重新发起',
        data: null,
        traceId: 't-1',
      }),
    )
    const wrapper = mountView()
    await tick()

    expect(wrapper.find('[data-state="expired"]').exists()).toBe(true)
    expect(wrapper.text()).toContain('任务已失效')
    expect(wrapper.text()).toContain('重新发起')
    expect(wrapper.text()).not.toContain('无缺口')
    // 终态后不再轮询
    const calls = vi.mocked(getGapTask).mock.calls.length
    await tick()
    expect(vi.mocked(getGapTask).mock.calls.length).toBe(calls)
    wrapper.unmount()
  })

  it('取消本次分析：停止轮询，结论 / 结果 / 内存映射都保持为空', async () => {
    // 永不终结的任务：状态一直是 RUNNING
    vi.mocked(getGapTask).mockResolvedValue(task('RUNNING'))
    const wrapper = mountView()
    await tick()
    const before = vi.mocked(getGapTask).mock.calls.length

    await wrapper.find('.btn-cancel').trigger('click')
    await flushPromises()
    await tick()
    await tick()

    expect(vi.mocked(getGapTask).mock.calls.length).toBe(before)
    const store = useGapStore()
    expect(store.viewState).toBe('idle')
    expect(store.conclusion).toBeNull()
    expect(store.result).toBeNull()
    expect(Object.keys(store.conclusions)).toHaveLength(0)
    expect(wrapper.findAll('.gap-card')).toHaveLength(0)
    wrapper.unmount()
  })

  it('刷新续看：URL 带 ?task= 时直接轮询该任务，不重新提交', async () => {
    mocks.route.query = { task: 'T-9' }
    const wrapper = mountView()
    await tick()

    expect(vi.mocked(submitGapTask)).not.toHaveBeenCalled()
    expect(vi.mocked(getGapTask)).toHaveBeenCalledWith('T-9', expect.anything())
    expect(wrapper.findAll('.gap-card')).toHaveLength(2)
    wrapper.unmount()
  })

  it('任务号进 URL：拿回 taskId 后写入 ?task=，便于刷新续看', async () => {
    const wrapper = mountView()
    await flushPromises()

    expect(mocks.replace).toHaveBeenCalled()
    const lastCall = mocks.replace.mock.calls.at(-1)?.[0] as { query: Record<string, string> }
    expect(lastCall.query.task).toBe('T-1')
    wrapper.unmount()
  })

  it('教师视图：下钻明细不渲染可唯一定位校外企业的字段，并说明非安全边界', async () => {
    useUserStore().setSession(
      { token: 'teacher-token', roles: ['TEACHER'], dataScope: '校内明细+校外聚合', userId: 'U-2' },
      'teacher',
    )
    // 运行时扩展字段（后端当前不会下发）：前端按角色隐藏，不能把值渲染出来
    const gapWithIdentity = {
      ...NORMAL_GAPS[0],
      enterpriseName: '校外某企业有限公司',
      originUrl: 'https://external.example.com/post/9527',
    } as unknown as GapDirectionVO
    vi.mocked(getGapTaskResult).mockResolvedValue(vo('正常', '', [gapWithIdentity]))

    const wrapper = mountView()
    await tick()
    await wrapper.findAll('.tag-drill')[0].trigger('click')
    await flushPromises()

    expect(wrapper.text()).not.toContain('校外某企业有限公司')
    expect(wrapper.text()).not.toContain('https://external.example.com/post/9527')
    expect(wrapper.text()).toContain('不是安全边界')
    expect(wrapper.text()).toContain('聚合计数')
    expect(wrapper.find('[data-basis-tags]').text()).toContain('3 个')
    wrapper.unmount()
  })
})
