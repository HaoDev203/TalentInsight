import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * 6.9.3 项目案例上传表单（v4.71 / P-88）。
 *
 * <p><b>为什么这几条断言值得写</b>：上传的失败点几乎都在「报文组装」——
 * 字段名拼错（`kpId` vs `kpIds`）、知识点没进报文、id 数组拼接用错分隔符，
 * 这些在后端只会表现为 40001「未关联知识点」或一条空关联记录，肉眼很难定位。
 * 所以直接对 `FormData` 逐字段断言，而不是只看「调用了一次」。
 *
 * <p>另一条护栏是**可见性**：教师不该看到上传按钮。这是界面可见性而非安全边界
 * （真正的拒绝在服务端 `WRITERS`），但让教师点到一个必然 403 的按钮同样是缺陷。
 */

vi.mock('@/api/resource', () => ({
  searchProjectCases: vi.fn(),
  getCoverage: vi.fn(),
  issueDownloadTicket: vi.fn(),
  fetchFileByTicket: vi.fn(),
  listCourses: vi.fn(),
  listKnowledgePoints: vi.fn(),
  uploadProjectCase: vi.fn(),
}))

vi.mock('@/router', () => ({
  default: { push: vi.fn(), replace: vi.fn(), currentRoute: { value: { path: '/', query: {} } } },
}))

import {
  fetchFileByTicket,
  issueDownloadTicket,
  listCourses,
  listKnowledgePoints,
  searchProjectCases,
  uploadProjectCase,
} from '@/api/resource'
import { useUserStore } from '@/stores/user'
import ProjectCaseView from '@/views/ProjectCaseView.vue'

const COURSES = [
  { id: '1', name: 'Java 程序设计', major: '软件工程', credit: 3, hours: 48, status: '启用' },
]

const POINTS = [
  { id: '11', courseId: '1', code: 'KP-01', name: 'Spring IoC', tagCount: 2, tagState: '已映射', tagIds: ['5'] },
  { id: '12', courseId: '1', code: 'KP-02', name: 'MyBatis 映射', tagCount: 1, tagState: '已映射', tagIds: ['6'] },
]

function login(roles: string[]): void {
  useUserStore().setSession({ token: 't', roles, dataScope: 'ALL', userId: '5' }, 'tester')
}

async function mountView(): Promise<ReturnType<typeof mount>> {
  const wrapper = mount(ProjectCaseView)
  await flushPromises()
  return wrapper
}

async function fillAndSubmit(wrapper: ReturnType<typeof mount>): Promise<void> {
  await wrapper.get('[data-test="toggle-upload"]').trigger('click')
  await flushPromises()
  await wrapper.get('[data-test="upload-name"]').setValue('电商订单系统实训')
  await wrapper.get('[data-test="upload-course"]').setValue('1')
  await flushPromises()

  // 勾第一个知识点
  await wrapper.findAll('.kp-item input[type="checkbox"]')[0].trigger('change')

  const fileInput = wrapper.get('[data-test="upload-file"]')
  const file = new File(['demo'], 'order.pdf', { type: 'application/pdf' })
  Object.defineProperty(fileInput.element, 'files', { value: [file], configurable: true })
  await fileInput.trigger('change')

  await wrapper.get('[data-test="upload-submit"]').trigger('click')
  await flushPromises()
}

describe('6.9.3 项目案例上传（P-88）', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.mocked(searchProjectCases).mockResolvedValue([])
    vi.mocked(listCourses).mockResolvedValue({ list: COURSES, total: '1' })
    vi.mocked(listKnowledgePoints).mockResolvedValue(POINTS)
    vi.mocked(uploadProjectCase).mockResolvedValue({ caseId: '7' })
  })

  it('专业负责人看得到上传入口，教师看不到（与后端 WRITERS 一致）', async () => {
    login(['MAJOR_LEADER'])
    const leaderView = await mountView()
    expect(leaderView.find('[data-test="toggle-upload"]').exists()).toBe(true)

    setActivePinia(createPinia())
    login(['TEACHER'])
    const teacherView = await mountView()
    expect(teacherView.find('[data-test="toggle-upload"]').exists()).toBe(false)
  })

  it('系统管理员也看得到上传入口：矩阵的「—」是职责分工，闸门按 D-37 对超管短路（spec 4.4 第 4 条）', async () => {
    login(['SYS_ADMIN'])
    const view = await mountView()

    // 后端 `AuthContext.requireAnyRole` 对 SYS_ADMIN 直接放行，实测 `POST /project-cases/upload`
    // 用 admin 令牌返回 200。若这里仍然藏着按钮，就是「接口能通、界面没入口」——
    // 超管只能靠手写 multipart 请求建案例，而他要找的入口看起来根本不存在。
    expect(view.find('[data-test="toggle-upload"]').exists()).toBe(true)
  })

  it('提交的 FormData 字段名与分隔符正确（kpIds 逗号分隔、类型与名称齐全）', async () => {
    login(['MAJOR_LEADER'])
    const wrapper = await mountView()

    await fillAndSubmit(wrapper)

    expect(uploadProjectCase).toHaveBeenCalledTimes(1)
    const form = vi.mocked(uploadProjectCase).mock.calls[0][0] as FormData
    expect(form.get('name')).toBe('电商订单系统实训')
    expect(form.get('resourceType')).toBe('案例文档')
    expect(form.get('kpIds')).toBe('11')
    expect((form.get('file') as File).name).toBe('order.pdf')
  })

  it('未勾选知识点时提交按钮禁用，不发必然失败的请求（DC-09）', async () => {
    login(['MAJOR_LEADER'])
    const wrapper = await mountView()

    await wrapper.get('[data-test="toggle-upload"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-test="upload-name"]').setValue('只有名字')
    await wrapper.get('[data-test="upload-course"]').setValue('1')
    await flushPromises()

    expect(wrapper.get('[data-test="upload-submit"]').attributes('disabled')).toBeDefined()
  })

  it('课程切换后重新拉取知识点，不把上一门课的选择带过去', async () => {
    login(['MAJOR_LEADER'])
    const wrapper = await mountView()

    await wrapper.get('[data-test="toggle-upload"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-test="upload-course"]').setValue('1')
    await flushPromises()
    await wrapper.findAll('.kp-item input[type="checkbox"]')[0].trigger('change')

    // 再选同一门课（模拟重新选择）：已选应被清空，避免言行不一致
    await wrapper.get('[data-test="upload-course"]').setValue('1')
    await flushPromises()

    const boxes = wrapper.findAll('.kp-item input[type="checkbox"]')
    expect(boxes.every((box) => !(box.element as HTMLInputElement).checked)).toBe(true)
  })

  it('下载先签令牌、再经请求实例取字节（直接开链接会被网关 401）', async () => {
    login(['MAJOR_LEADER'])
    vi.mocked(searchProjectCases).mockResolvedValue([
      {
        id: '2',
        name: '案例 A',
        resourceType: '案例文档',
        fileName: 'a.txt',
        sizeBytes: 10,
        industryScene: '软件开发',
        downloadable: true,
        knowledgePointIds: ['11'],
      },
    ])
    vi.mocked(issueDownloadTicket).mockResolvedValue({
      token: 'tk',
      location: '/api/v1/files/tk',
      expiresAtEpochSecond: '1796367853',
    })
    vi.mocked(fetchFileByTicket).mockResolvedValue(new Blob(['demo']))
    const createObjectURL = vi.fn(() => 'blob:mock')
    const revokeObjectURL = vi.fn()
    Object.defineProperty(globalThis.URL, 'createObjectURL', { value: createObjectURL, configurable: true })
    Object.defineProperty(globalThis.URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true })

    const wrapper = await mountView()
    const download = wrapper.findAll('button').find((b) => b.text().includes('下载'))
    await download!.trigger('click')
    await flushPromises()

    expect(issueDownloadTicket).toHaveBeenCalledWith('2')
    // 关键：用返回的 location 走请求实例，而不是把 location 塞给 <a href>
    expect(fetchFileByTicket).toHaveBeenCalledWith('/api/v1/files/tk')
    expect(createObjectURL).toHaveBeenCalled()
  })
})
