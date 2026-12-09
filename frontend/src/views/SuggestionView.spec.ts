import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * 6.9.4 课程更新建议——审批与回显（v4.71 / P-87；v5.01 审批入口与后端闸门同口径）。
 *
 * <p><b>提交表单已移到「课程缺口分析」页</b>（2026-12-09 用户裁决：审批页只有专业负责人
 * 等角色进得去，教师从缺口出发提交不该被路由权限挡住）。本页只剩审批与进度查看，
 * 因此这里的护栏聚焦两件事：列表把 id 回显成名称（课程 / 标签都查得到）、
 * 审批按钮按角色与自批规则出现（CK-57 / spec 4.4 第 4 条）。
 */

vi.mock('@/api/resource', () => ({
  listCourses: vi.fn(),
  listSuggestions: vi.fn(),
  reviewSuggestion: vi.fn(),
}))

/**
 * 标签候选走 `@/api/governance`（tasks 6.9.17）：列表把 `relatedSkillTagId` 回显成
 * 名称依赖这份候选；不打桩会让回退逻辑被真实请求结果干扰。
 */
vi.mock('@/api/governance', () => ({
  listCourseTags: vi.fn(),
}))

/**
 * `@/api/request` 顶层 `import router from '@/router'`。不打桩会让真实路由表连同
 * 20 个视图一起加载，而下面已把 `vue-router` 换成最小假模块。
 */
vi.mock('vue-router', () => ({
  useRoute: () => ({ query: {} }),
}))

vi.mock('@/router', () => ({
  default: { push: vi.fn(), replace: vi.fn(), currentRoute: { value: { path: '/', query: {} } } },
}))

import { listCourseTags } from '@/api/governance'
import { listCourses, listSuggestions, reviewSuggestion } from '@/api/resource'
import { useUserStore } from '@/stores/user'
import SuggestionView from '@/views/SuggestionView.vue'

const COURSES = [
  { id: '1', name: 'Java 程序设计', major: '软件工程', credit: 3, hours: 48, status: '启用' },
  { id: '2', name: '数据库原理与应用', major: '软件工程', credit: 3, hours: 48, status: '启用' },
]

/** 标签 id 刻意取 101/102 这类「界面上任何地方都不出现」的自增值。 */
const COURSE_TAGS = [
  { id: '101', name: 'Spring 框架', category: '工具' },
  { id: '102', name: '容器编排', category: '技能' },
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

describe('6.9.4 课程更新建议——审批与回显', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.mocked(listCourses).mockResolvedValue({ list: COURSES, total: '2' })
    vi.mocked(listCourseTags).mockResolvedValue(COURSE_TAGS)
    vi.mocked(listSuggestions).mockResolvedValue([])
  })

  it('列表把 relatedSkillTagId 回显成标签名，查不到时回退成 #id', async () => {
    login(['TEACHER'])
    vi.mocked(listSuggestions).mockResolvedValue([
      suggestion({ id: '1', relatedSkillTagId: '101' }),
      suggestion({ id: '2', relatedSkillTagId: '999', content: '关联了已停用标签的旧建议' }),
    ])

    const wrapper = await mountView()
    const text = wrapper.text()

    expect(text).toContain('关联标签 Spring 框架')
    expect(text).toContain('关联标签 #999')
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

  it('负责人只在「非本人提交且待审批」的行上看到审批按钮（CK-57）', async () => {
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

  it('系统管理员对「非本人待审批」建议有审批入口并能提交通过（spec 4.4 第 4 条）', async () => {
    // 后端 `REVIEWERS` 只写 MAJOR_LEADER，`requireAnyRole` 对 SYS_ADMIN 短路放行；
    // 界面若只认 MAJOR_LEADER，超管看到一排「待审批」却没有任何按钮——
    // 「接口能通、入口看不见」，与 v4.99 的提交入口是同一种缺陷。
    login(['SYS_ADMIN'], '1')
    vi.mocked(listSuggestions).mockResolvedValue([suggestion({ id: '1', proposerId: '5' })])
    vi.mocked(reviewSuggestion).mockResolvedValue(undefined as never)

    const wrapper = await mountView()
    const approve = wrapper.findAll('button').find((b) => b.text() === '通过')
    expect(approve).toBeTruthy()

    await approve!.trigger('click')
    await flushPromises()

    // 报文里只传决策，审批人取自服务端令牌（4.5.6 判据）
    expect(vi.mocked(reviewSuggestion).mock.calls[0][0]).toBe('1')
    expect(vi.mocked(reviewSuggestion).mock.calls[0][1].decision).toBe('approve')
  })

  it('超管可审批自己提交的建议（v3.12 人类裁决：超管拥有最高权限）', async () => {
    // 自批限制只针对「专业负责人」，超管豁免：服务端由 `auth.isSuperAdmin()` 传给领域，
    // 界面若还按 proposerId 隐藏按钮，超管就永远批不了自己提的那几条。
    login(['SYS_ADMIN'], '1')
    vi.mocked(listSuggestions).mockResolvedValue([suggestion({ id: '6', proposerId: '1' })])
    vi.mocked(reviewSuggestion).mockResolvedValue(undefined as never)

    const wrapper = await mountView()
    const row = wrapper.get('[data-id]')
    const approve = row.findAll('button').find((b) => b.text() === '通过')
    expect(approve).toBeTruthy()

    await approve!.trigger('click')
    await flushPromises()
    expect(vi.mocked(reviewSuggestion).mock.calls[0][0]).toBe('6')
    expect(vi.mocked(reviewSuggestion).mock.calls[0][1].decision).toBe('approve')
  })
})
