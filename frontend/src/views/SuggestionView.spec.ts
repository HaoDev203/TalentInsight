import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * 6.9.4 课程更新建议交互（v4.71 / P-87）。
 *
 * <p><b>本用例要钉住的是「不查 id 也能选课程」</b>：改造前课程是文本框，用户必须知道
 * 课程主键；改造后是下拉，选项来自 `GET /resource/courses`、提交仍传 id。
 * 因此断言两个方向——界面显示的是**名称**、报文里传的是 **id**。
 * 只断言后者会漏掉「下拉里塞的也是 id」这种退化。
 *
 * <p>另两条是回归护栏：依据为空不得提交、审批按钮只对非本人的专业负责人出现。
 */

vi.mock('@/api/resource', () => ({
  listCourses: vi.fn(),
  listSuggestions: vi.fn(),
  submitSuggestion: vi.fn(),
  reviewSuggestion: vi.fn(),
}))

vi.mock('vue-router', () => ({
  useRoute: () => ({ query: {} }),
}))

/**
 * `@/api/request` 顶层 `import router from '@/router'`。不打桩会让真实路由表连同
 * 20 个视图一起加载，而上面已把 `vue-router` 换成只有 `useRoute` 的假模块。
 */
vi.mock('@/router', () => ({
  default: { push: vi.fn(), replace: vi.fn(), currentRoute: { value: { path: '/', query: {} } } },
}))

import { listCourses, listSuggestions, submitSuggestion } from '@/api/resource'
import { useUserStore } from '@/stores/user'
import SuggestionView from '@/views/SuggestionView.vue'

const COURSES = [
  { id: '1', name: 'Java 程序设计', major: '软件工程', credit: 3, hours: 48, status: '启用' },
  { id: '2', name: '数据库原理与应用', major: '软件工程', credit: 3, hours: 48, status: '启用' },
]

function suggestion(overrides: Record<string, unknown> = {}) {
  return {
    id: '1',
    courseId: '1',
    proposerId: '9',
    content: '建议增加 Spring 框架章节',
    basis: '紧缺标签中含 Spring 需求',
    relatedSkillTagId: '',
    relatedMetricCode: '',
    status: '待审批',
    approverId: '',
    approvedAt: '',
    rejectReason: '',
    ...overrides,
  }
}

function login(roles: string[], userId = '9'): void {
  useUserStore().setSession({ token: 't', roles, dataScope: 'ALL', userId }, 'tester')
}

async function mountView(): Promise<ReturnType<typeof mount>> {
  const wrapper = mount(SuggestionView)
  await flushPromises()
  return wrapper
}

function submitButton(wrapper: ReturnType<typeof mount>) {
  return wrapper.findAll('button').find((button) => button.text().includes('提交建议'))
}

describe('6.9.4 课程更新建议（P-87）', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.mocked(listCourses).mockResolvedValue({ list: COURSES, total: '2' })
    vi.mocked(listSuggestions).mockResolvedValue([])
    vi.mocked(submitSuggestion).mockResolvedValue({ suggestionId: '7' })
  })

  it('课程是下拉且显示课程名，用户不需要知道课程 id', async () => {
    login(['TEACHER'])
    const wrapper = await mountView()

    const select = wrapper.get('[data-test="course-select"]')
    const options = select.findAll('option').map((option) => option.text())

    expect(options).toContain('Java 程序设计')
    expect(options).toContain('数据库原理与应用')
    // 占位项存在，证明没有默认替用户选一门课
    expect(options[0]).toBe('请选择课程')
  })

  it('提交时传的是课程 id 而不是课程名', async () => {
    login(['TEACHER'])
    const wrapper = await mountView()

    await wrapper.get('[data-test="course-select"]').setValue('2')
    const textareas = wrapper.findAll('textarea')
    await textareas[0].setValue('建议把 Redis 纳入实训')
    await textareas[1].setValue('2026 年岗位标签中出现 Redis 需求')

    await submitButton(wrapper)!.trigger('click')
    await flushPromises()

    expect(submitSuggestion).toHaveBeenCalledTimes(1)
    const payload = vi.mocked(submitSuggestion).mock.calls[0][0]
    expect(payload.courseId).toBe('2')
    expect(payload.content).toBe('建议把 Redis 纳入实训')
  })

  it('依据为空时提交按钮禁用（AC-31 的前端拦截，不靠后端 40001）', async () => {
    login(['TEACHER'])
    const wrapper = await mountView()

    await wrapper.get('[data-test="course-select"]').setValue('1')
    await wrapper.findAll('textarea')[0].setValue('只有内容没有依据')

    expect(submitButton(wrapper)!.attributes('disabled')).toBeDefined()
  })

  it('列表把 courseId 回显成课程名，查不到时回退成原始 id', async () => {
    login(['TEACHER'])
    vi.mocked(listSuggestions).mockResolvedValue([
      suggestion({ id: '1', courseId: '1' }),
      suggestion({ id: '2', courseId: '999', content: '未知课程的旧建议' }),
    ])

    const wrapper = await mountView()
    const text = wrapper.text()

    expect(text).toContain('课程 Java 程序设计')
    expect(text).toContain('课程 999')
  })

  it('审批按钮只出现在「非本人提交且待审批」的行上（D-27）', async () => {
    login(['MAJOR_LEADER'], '5')
    vi.mocked(listSuggestions).mockResolvedValue([
      suggestion({ id: '1', proposerId: '9' }),
      suggestion({ id: '2', proposerId: '5', content: '我自己提的' }),
    ])

    const wrapper = await mountView()
    const rows = wrapper.findAll('[data-id]')

    expect(rows[0].findAll('button').some((b) => b.text() === '通过')).toBe(true)
    // 自批：后端也会拦，但界面不该给出一个必然失败的按钮
    expect(rows[1].findAll('button').some((b) => b.text() === '通过')).toBe(false)
  })
})
