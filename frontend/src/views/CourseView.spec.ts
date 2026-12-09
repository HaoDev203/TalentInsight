import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi, afterEach } from 'vitest'

/**
 * 6.9.11 / P-97 课程新建与标签选择（v4.94、plan 6.3 v0.55）。
 *
 * <p><b>要钉住的是「不查主键也能干活」</b>：改造前这页只能看——没有新建课程的入口，
 * 新增技能点要手填 `标签 id（逗号分隔）`，而 `skill_tag.id` 是自增主键，使用者既看不到
 * 也猜不到。因此每个能力都断言两个方向：**界面显示名称、报文传 id**。
 * 只断言后者会漏掉「选项里塞的也是 id」这种退化（P-87 同一教训）。
 *
 * <p>另两条是回归护栏：课程必填字段缺失时不发请求（不靠后端 `40001` 才发现）；
 * 一条标签都不勾仍可提交，且提交后显示「未关联标签」——AC-59 要求「未关联」是显式状态，
 * 不能因为做了选择器就把挂标签变成隐式必填。
 */

vi.mock('@/api/resource', () => ({
  listCourses: vi.fn(),
  createCourse: vi.fn(),
  deleteCourse: vi.fn(),
  listKnowledgePoints: vi.fn(),
  createKnowledgePoint: vi.fn(),
  updateKnowledgePoint: vi.fn(),
}))

vi.mock('@/api/governance', () => ({
  listCourseTags: vi.fn(),
}))

/**
 * `@/api/request` 顶层 `import router from '@/router'`。不打桩会让真实路由表连同
 * 全部视图一起加载，而下面已把 `vue-router` 换成最小假模块。
 */
vi.mock('vue-router', () => ({
  useRoute: () => ({ query: {} }),
}))

vi.mock('@/router', () => ({
  default: { push: vi.fn(), replace: vi.fn(), currentRoute: { value: { path: '/', query: {} } } },
}))

import { listCourseTags } from '@/api/governance'
import {
  createCourse,
  createKnowledgePoint,
  deleteCourse,
  listCourses,
  listKnowledgePoints,
  updateKnowledgePoint,
} from '@/api/resource'
import CourseView from '@/views/CourseView.vue'

const COURSES = [
  { id: '1', name: 'Java 程序设计', major: '软件工程', credit: 3, hours: 48, status: '在用' },
]

const TAGS = [
  { id: '101', name: 'Spring 框架', category: '技能' },
  { id: '102', name: 'Docker 容器技术', category: '工具' },
]

function kp(overrides: Record<string, unknown> = {}) {
  return {
    id: '9',
    courseId: '1',
    code: 'KP-JAVA-03',
    name: '依赖注入',
    tagCount: 0,
    tagState: '未关联',
    tagIds: [],
    ...overrides,
  }
}

async function mountView(): Promise<ReturnType<typeof mount>> {
  const wrapper = mount(CourseView)
  await flushPromises()
  return wrapper
}

function buttonByText(wrapper: ReturnType<typeof mount>, text: string) {
  return wrapper.findAll('button').find((button) => button.text().includes(text))
}

describe('6.9.11 课程新建与标签选择（P-97）', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.mocked(listCourses).mockResolvedValue({ list: COURSES, total: '1' })
    vi.mocked(listCourseTags).mockResolvedValue(TAGS)
    vi.mocked(listKnowledgePoints).mockResolvedValue([kp()])
    vi.mocked(createCourse).mockResolvedValue({ courseId: '2' })
    vi.mocked(createKnowledgePoint).mockResolvedValue({ kpId: '10' })
    vi.mocked(updateKnowledgePoint).mockResolvedValue({ kpId: '9' })
  })

  it('新建课程提交 spec B.7 五项，且不提交后端不采纳的 code', async () => {
    const wrapper = await mountView()

    await buttonByText(wrapper, '新建课程')!.trigger('click')
    await wrapper.get('[data-test="course-name"]').setValue('数据结构与算法')
    await wrapper.get('[data-test="course-major"]').setValue('软件工程')
    await wrapper.get('[data-test="course-credit"]').setValue('3')
    await wrapper.get('[data-test="course-hours"]').setValue('48')
    await wrapper.get('[data-test="course-status"]').setValue('在用')

    await wrapper.get('[data-test="course-submit"]').trigger('click')
    await flushPromises()

    expect(createCourse).toHaveBeenCalledTimes(1)
    const payload = vi.mocked(createCourse).mock.calls[0][0]
    expect(payload).toEqual({
      name: '数据结构与算法',
      major: '软件工程',
      credit: 3,
      hours: 48,
      status: '在用',
    })
    expect('code' in payload).toBe(false)
    // 建成后要重取列表，否则新课程只能靠刷新页面才看得见
    expect(listCourses).toHaveBeenCalledTimes(2)
  })

  it('缺适用专业时前端不提交，先给出可读提示', async () => {
    const wrapper = await mountView()

    await buttonByText(wrapper, '新建课程')!.trigger('click')
    await wrapper.get('[data-test="course-name"]').setValue('只有名字的课')
    await wrapper.get('[data-test="course-submit"]').trigger('click')
    await flushPromises()

    expect(createCourse).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('适用专业不能为空')
  })

  it('标签选项来自课程技能标签库，界面上看到的是名称而不是主键', async () => {
    const wrapper = await mountView()

    expect(listCourseTags).toHaveBeenCalledTimes(1)
    // 技能点表单收进弹窗：先点「新建技能点」掀开弹层再校验候选
    await buttonByText(wrapper, '新建技能点')!.trigger('click')
    const options = wrapper.findAll('[data-test="kp-tag"]')
    expect(options).toHaveLength(2)
    expect(wrapper.text()).toContain('Spring 框架')
    expect(wrapper.text()).toContain('Docker 容器技术')
    // 退化信号：候选里直接摆出 id 数字，使用者仍要知道 101 是哪条
    expect(options[0].text()).not.toContain('101')
  })

  it('勾选标签后提交报文里是多值 id 数组', async () => {
    const wrapper = await mountView()
    await buttonByText(wrapper, '新建技能点')!.trigger('click')

    await wrapper.get('[data-test="kp-code"]').setValue('KP-JAVA-03')
    await wrapper.get('[data-test="kp-name"]').setValue('依赖注入')
    const options = wrapper.findAll('[data-test="kp-tag"]')
    await options[0].setValue(true)
    await options[1].setValue(true)

    await wrapper.get('[data-test="kp-submit"]').trigger('click')
    await flushPromises()

    expect(createKnowledgePoint).toHaveBeenCalledTimes(1)
    const payload = vi.mocked(createKnowledgePoint).mock.calls[0][0]
    expect(payload.courseId).toBe('1')
    expect(payload.tagIds).toEqual(['101', '102'])
  })

  it('一条标签都不勾也能提交，且该技能点显式标「未关联标签」（AC-59）', async () => {
    const wrapper = await mountView()
    await buttonByText(wrapper, '新建技能点')!.trigger('click')

    await wrapper.get('[data-test="kp-code"]').setValue('KP-JAVA-04')
    await wrapper.get('[data-test="kp-name"]').setValue('事务管理')
    await wrapper.get('[data-test="kp-submit"]').trigger('click')
    await flushPromises()

    expect(createKnowledgePoint).toHaveBeenCalledTimes(1)
    expect(vi.mocked(createKnowledgePoint).mock.calls[0][0].tagIds).toEqual([])
    expect(wrapper.text()).toContain('未关联标签')
    expect(wrapper.text()).toContain('不计入覆盖率分母')
  })

  it('列表把 tagIds 回显成标签名称，不再显示裸 id', async () => {
    vi.mocked(listKnowledgePoints).mockResolvedValue([
      kp({ tagIds: ['101'], tagCount: 1, tagState: '已关联' }),
    ])

    const wrapper = await mountView()
    const text = wrapper.text()

    expect(text).toContain('Spring 框架')
    expect(text).not.toContain('标签：101')
  })
})

/**
 * v4.95：技能点改标签（P-70 / P-97 收尾；plan 6.3 v0.56）。
 *
 * <p><b>要钉住的是「改属性不必重建对象」</b>：改造前想改一个标签，必须先想出一个合法编码
 * （`^KP-[A-Z]{2,6}-\d{2}$`）和一个名称，否则连提交按钮都过不去——标签是技能点的属性，
 * 不该成为重建技能点的理由。
 *
 * <p>提交的是**目标集合**，所以每条用例都断言「报文里到底有什么」，而不只看调用过：
 * 只测「加了标签」会漏掉「解除不生效」，而那正是 P-70 在界面上的原症状
 * （保存成功、库里没变）。
 */
describe('v4.95 技能点改标签（复用已有点，不重建）', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.mocked(listCourses).mockResolvedValue({ list: COURSES, total: '1' })
    vi.mocked(listCourseTags).mockResolvedValue(TAGS)
    vi.mocked(listKnowledgePoints).mockResolvedValue([
      kp({ id: '9', code: 'KP-JAVA-03', name: '依赖注入', tagIds: ['101'], tagCount: 1, tagState: '已关联' }),
    ])
    vi.mocked(createCourse).mockResolvedValue({ courseId: '2' })
    vi.mocked(createKnowledgePoint).mockResolvedValue({ kpId: '10' })
    vi.mocked(updateKnowledgePoint).mockResolvedValue({ kpId: '9' })
  })

  it('点「改标签」进入编辑态：编码 / 名称只读，标签按已有关联预勾', async () => {
    const wrapper = await mountView()

    await buttonByText(wrapper, '改标签')!.trigger('click')
    await flushPromises()

    // 编辑态不该还有输入框——出现了就说明仍在逼用户重填
    expect(wrapper.find('[data-test="kp-code"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="kp-name"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="kp-edit-code"]').text()).toContain('KP-JAVA-03')
    expect(wrapper.get('[data-test="kp-edit-name"]').text()).toContain('依赖注入')

    const options = wrapper.findAll('[data-test="kp-tag"]')
    expect((options[0].element as HTMLInputElement).checked).toBe(true)
    expect((options[1].element as HTMLInputElement).checked).toBe(false)
  })

  it('取消一个、新增一个 → 报文是提交后的完整集合，且不调新建接口', async () => {
    const wrapper = await mountView()
    await buttonByText(wrapper, '改标签')!.trigger('click')
    await flushPromises()

    const options = wrapper.findAll('[data-test="kp-tag"]')
    await options[0].setValue(false)
    await options[1].setValue(true)
    await wrapper.get('[data-test="kp-submit"]').trigger('click')
    await flushPromises()

    expect(updateKnowledgePoint).toHaveBeenCalledTimes(1)
    const [id, payload] = vi.mocked(updateKnowledgePoint).mock.calls[0]
    expect(id).toBe('9')
    expect(payload).toEqual({ code: 'KP-JAVA-03', name: '依赖注入', tagIds: ['102'] })
    // 改标签不是新建：走错接口会在列表里多出一条同名技能点
    expect(createKnowledgePoint).not.toHaveBeenCalled()
  })

  it('编辑态把标签全部取消 → 报文 tagIds 为空数组（回到未关联，AC-59）', async () => {
    const wrapper = await mountView()
    await buttonByText(wrapper, '改标签')!.trigger('click')
    await flushPromises()

    await wrapper.findAll('[data-test="kp-tag"]')[0].setValue(false)
    await wrapper.get('[data-test="kp-submit"]').trigger('click')
    await flushPromises()

    expect(vi.mocked(updateKnowledgePoint).mock.calls[0][1].tagIds).toEqual([])
  })

  it('新建态仍要求编码与名称：缺了不发请求，并给出可读提示', async () => {
    const wrapper = await mountView()
    await buttonByText(wrapper, '新建技能点')!.trigger('click')

    await wrapper.get('[data-test="kp-submit"]').trigger('click')
    await flushPromises()

    expect(createKnowledgePoint).not.toHaveBeenCalled()
    expect(updateKnowledgePoint).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('请先选择课程，并填写技能点编码与名称')
  })
})

/**
 * v4.96：删除课程（AC-74 / tasks 6.9.13、plan 6.3 v0.57）。
 *
 * <p><b>要钉住的是「确认之后才动手」</b>：这是本页唯一的破坏性操作，删掉的是一整门课
 * 连同它下面的技能点。所以每条用例都从「确认框返回什么」这个开关出发——
 * 只断言「点了删除会调接口」挡不住「点了取消还照删」，而那种退化在界面上完全看不出来
 * （点了取消、刷新一下，课没了）。
 *
 * <p>另两条：删掉的正是当前选中课程时，右侧不能继续挂着它的技能点（看起来像没删干净）；
 * 失败文案必须上屏——服务端说「课程不存在」或「同名占用」都要原样让人看到。
 */
describe('v4.96 删除课程（AC-74）', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.mocked(listCourses).mockResolvedValue({ list: COURSES, total: '1' })
    vi.mocked(listCourseTags).mockResolvedValue(TAGS)
    vi.mocked(listKnowledgePoints).mockResolvedValue([kp()])
    vi.mocked(deleteCourse).mockResolvedValue(undefined)
  })

  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('确认框点取消 → 一次都不调删除接口', async () => {
    const wrapper = await mountView()
    const confirmSpy = vi.spyOn(window, 'confirm').mockReturnValue(false)

    await buttonByText(wrapper, '删除')!.trigger('click')
    await flushPromises()

    expect(confirmSpy).toHaveBeenCalledTimes(1)
    // 文案必须点名连带范围：只说「确定删除吗」等于让人在不知道代价的情况下点确定
    expect(String(confirmSpy.mock.calls[0][0])).toContain('知识技能点')
    expect(deleteCourse).not.toHaveBeenCalled()
  })

  it('确认后按该行 id 调 DELETE，并重新拉课程列表', async () => {
    const wrapper = await mountView()
    vi.spyOn(window, 'confirm').mockReturnValue(true)

    await buttonByText(wrapper, '删除')!.trigger('click')
    await flushPromises()

    expect(deleteCourse).toHaveBeenCalledTimes(1)
    expect(vi.mocked(deleteCourse).mock.calls[0][0]).toBe('1')
    // 删完必须重取：不刷新的话被删的课还挂在左侧，与「删除成功」自相矛盾
    expect(listCourses).toHaveBeenCalledTimes(2)
  })

  it('删掉的正是当前选中课程 → 右侧不再留着它的技能点', async () => {
    const wrapper = await mountView()
    expect(wrapper.text()).toContain('依赖注入')
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    vi.mocked(listCourses).mockResolvedValue({ list: [], total: '0' })

    await buttonByText(wrapper, '删除')!.trigger('click')
    await flushPromises()

    // 右边还挂着已删课程的技能点，等于让人以为只删了一半
    expect(wrapper.text()).not.toContain('依赖注入')
    expect(wrapper.text()).toContain('未选择课程')
  })

  it('删除失败 → 服务端文案上屏，不吞成静默成功', async () => {
    const wrapper = await mountView()
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    vi.mocked(deleteCourse).mockRejectedValue(new Error('课程不存在：1'))

    await buttonByText(wrapper, '删除')!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('课程不存在：1')
  })
})
