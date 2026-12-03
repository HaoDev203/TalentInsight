import { defineComponent, h, nextTick } from 'vue'
import { mount, type VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia, type Pinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * 6.5.1 数据导入前置交互测试（tasks 6.5.1 / plan 10.1）。
 *
 * <p>只测页面自身的编排：上传 → 字段映射确认 → 进度轮询（3s，可取消）→ 逐行统计。
 * 后端一律用 `vi.mock('@/api/import')` 顶掉，不发真实请求；通用组件用 stub，
 * 映射面板保留真实组件（原生下拉，可直接 `setValue`），否则「必填列未映射」这条
 * 判据就变成测 stub 自己，而不是测页面。
 *
 * <p>轮询用假定时器：真实 `setInterval` 会让用例既慢又不确定；`advanceTimersByTime(3000)`
 * 之后断言 `getProgress` 次数增加，才能证明间隔确实是 3 秒而不是「差不多 3 秒」。
 *
 * <p>除四步主线外，还覆盖用户列出的四项前置要求：失败清单实际渲染 3 行明细、
 * `FormData` 的 `onUploadProgress` 真的驱动进度、人工补录出处为空在前端即拦截、
 * 以及直接打开 `/import/:taskId/rows` 进结果态且不启动轮询。
 */

vi.mock('@/api/import', () => ({
  createTask: vi.fn(),
  getProgress: vi.fn(),
  submitFieldMap: vi.fn(),
  getRows: vi.fn(),
  manualEntry: vi.fn(),
}))

/** 路由参数可逐用例改写：验证「直接打开 /import/:taskId/rows」时不重启轮询。 */
const { routeState, pushMock } = vi.hoisted(() => ({
  routeState: {
    params: {} as Record<string, string>,
    query: {} as Record<string, string>,
    fullPath: '/import',
  },
  pushMock: vi.fn(),
}))

vi.mock('vue-router', () => ({
  useRoute: () => routeState,
  useRouter: () => ({ push: pushMock }),
}))

import * as api from '@/api/import'
import ImportView from '@/views/ImportView.vue'

/** 与 5.8.2 的 ImportFlowIT 对齐：20 行、17 入库、3 行缺出处被拒。 */
const ALL_ROWS = [
  ...Array.from({ length: 17 }, (_, i) => ({
    rowNo: i + 1,
    status: 'SUCCESS',
    errorField: '',
    reason: '',
  })),
  { rowNo: 18, status: 'FAILED', errorField: 'originUrl', reason: '出处缺失' },
  { rowNo: 19, status: 'FAILED', errorField: 'originUrl', reason: '出处缺失' },
  { rowNo: 20, status: 'FAILED', errorField: 'originUrl', reason: '出处缺失' },
]
const FAILED_ROWS = ALL_ROWS.filter((row) => row.status === 'FAILED')

function task(status: string, success: number, failed: number, progress: number) {
  return { taskId: 'T-1', status, total: 20, success, failed, progress, reason: '' }
}

/** FileUploader 的替身：保留 upload / retry 事件契约，并暴露页面透传的进度值。 */
const FileUploaderStub = defineComponent({
  name: 'FileUploader',
  props: { progress: { type: Number, default: 0 } },
  emits: ['upload', 'retry', 'reject', 'update:modelValue'],
  setup(props, { emit }) {
    const makeFile = () =>
      new File(['jobTitle,enterpriseName,originUrl'], 'posts.csv', { type: 'text/csv' })
    return () =>
      h('div', { class: 'uploader-stub' }, [
        // 断言 FormData 的 onUploadProgress 没被页面吞掉，而不只是「回调传下去了」
        h('span', { class: 'stub-progress' }, String(props.progress)),
        h(
          'button',
          {
            type: 'button',
            class: 'stub-upload',
            onClick: () => emit('upload', makeFile()),
          },
          '选择并上传',
        ),
        h(
          'button',
          { type: 'button', class: 'stub-retry', onClick: () => emit('retry', makeFile()) },
          '重试',
        ),
      ])
  },
})

let pinia: Pinia
let progressCalls = 0

/** 假定时器下 flushPromises 依赖 setTimeout 不会自行推进，改用微任务轮询收敛。 */
async function settle(): Promise<void> {
  for (let i = 0; i < 8; i += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

async function advance(ms: number): Promise<void> {
  vi.advanceTimersByTime(ms)
  await settle()
}

function mountView(): VueWrapper {
  return mount(ImportView, {
    global: {
      plugins: [pinia],
      stubs: {
        FileUploader: FileUploaderStub,
        'file-uploader': FileUploaderStub,
        DataTable: true,
        'data-table': true,
        'el-button': true,
        'el-pagination': true,
        'el-select': true,
        'el-option': true,
        'el-input': true,
        'el-dialog': true,
        'el-drawer': true,
      },
    },
  })
}

async function upload(wrapper: VueWrapper): Promise<void> {
  await wrapper.find('.stub-upload').trigger('click')
  await settle()
}

/** 登记三条表头并填满三个必填系统列。 */
async function fillMapping(wrapper: VueWrapper): Promise<void> {
  await wrapper.find('.header-input').setValue('岗位名称,企业名称,原文链接')
  await wrapper.find('.btn-add-headers').trigger('click')
  await settle()
  await wrapper.find('select[data-field="jobTitle"]').setValue('岗位名称')
  await wrapper.find('select[data-field="enterpriseName"]').setValue('企业名称')
  await wrapper.find('select[data-field="originUrl"]').setValue('原文链接')
  await settle()
}

/** 让轮询永不进入完成态，专用于间隔 / 取消 / unmount 三个用例。 */
function keepRunning(): void {
  vi.mocked(api.getProgress).mockImplementation(async (id) => ({
    ...task('RUNNING', 0, 0, 30),
    taskId: id,
  }))
}

beforeEach(() => {
  pinia = createPinia()
  setActivePinia(pinia)
  vi.clearAllMocks()
  vi.useFakeTimers()
  progressCalls = 0
  routeState.params = {}
  routeState.query = {}
  routeState.fullPath = '/import'

  vi.mocked(api.createTask).mockImplementation(async (_form, onProgress) => {
    // 进度回调必须由页面透传到 api，这里主动触发一次以验证它没被吞掉
    onProgress?.({ loaded: 40, total: 100 } as never)
    return { taskId: 'T-1', status: 'MAPPING_REQUIRED' }
  })
  vi.mocked(api.submitFieldMap).mockResolvedValue(task('RUNNING', 0, 0, 0))
  vi.mocked(api.getProgress).mockImplementation(async (id) => {
    progressCalls += 1
    return progressCalls < 3
      ? { ...task('RUNNING', 0, 0, progressCalls * 30), taskId: id }
      : { ...task('DONE', 17, 3, 100), taskId: id }
  })
  vi.mocked(api.getRows).mockImplementation(async (_id, params) => {
    const list = params?.status === 'FAILED' ? FAILED_ROWS : ALL_ROWS
    return { list, total: String(list.length), page: params?.page ?? 1, size: params?.size ?? 20 }
  })
  vi.mocked(api.manualEntry).mockResolvedValue({ postId: 'P-1', snapshotVersion: 1 })
})

afterEach(() => {
  vi.useRealTimers()
})

describe('6.5.1 数据导入四步流程', () => {
  it('上传 → 映射确认 → 进度轮询 → 逐行统计四步，结果页显示 17 成功 / 3 失败与失败清单入口', async () => {
    const wrapper = mountView()
    await settle()

    expect(wrapper.text()).toContain('步骤 1')
    await upload(wrapper)

    expect(vi.mocked(api.createTask)).toHaveBeenCalledTimes(1)
    const [form, onProgress] = vi.mocked(api.createTask).mock.calls[0]
    expect(form).toBeInstanceOf(FormData)
    expect(typeof onProgress).toBe('function')

    expect(wrapper.text()).toContain('步骤 2')
    await fillMapping(wrapper)
    await wrapper.find('.btn-next').trigger('click')
    await settle()

    expect(vi.mocked(api.submitFieldMap)).toHaveBeenCalledTimes(1)
    expect(wrapper.text()).toContain('步骤 3')
    // 进入进度步骤先取一次，随后按 3s 间隔继续
    expect(vi.mocked(api.getProgress)).toHaveBeenCalledTimes(1)

    await advance(3000)
    await advance(3000)
    await settle()

    expect(wrapper.text()).toContain('步骤 4')
    expect(wrapper.text()).toContain('成功 17 行')
    expect(wrapper.text()).toContain('失败 3 行')
    expect(wrapper.text()).toContain('查看失败清单')
    expect(vi.mocked(api.getRows)).toHaveBeenCalled()
    // 结果页有可分享 URL，与「直接打开 rows 路由」成对验证
    expect(pushMock).toHaveBeenCalledWith({ path: '/import/T-1/rows' })
    wrapper.unmount()
  })

  it('轮询间隔固定 3s：advanceTimersByTime(3000) 后 getProgress 次数增加', async () => {
    keepRunning()
    const wrapper = mountView()
    await settle()
    await upload(wrapper)
    await fillMapping(wrapper)
    await wrapper.find('.btn-next').trigger('click')
    await settle()

    const before = vi.mocked(api.getProgress).mock.calls.length
    await advance(2999)
    expect(vi.mocked(api.getProgress).mock.calls.length).toBe(before)

    await advance(1)
    expect(vi.mocked(api.getProgress).mock.calls.length).toBeGreaterThan(before)

    const atThreeSeconds = vi.mocked(api.getProgress).mock.calls.length
    vi.advanceTimersByTime(3000)
    await settle()
    expect(vi.mocked(api.getProgress).mock.calls.length).toBeGreaterThan(atThreeSeconds)
    wrapper.unmount()
  })

  it('可取消轮询：点击取消后计时器不再触发', async () => {
    keepRunning()
    const wrapper = mountView()
    await settle()
    await upload(wrapper)
    await fillMapping(wrapper)
    await wrapper.find('.btn-next').trigger('click')
    await settle()

    await wrapper.find('.btn-cancel-poll').trigger('click')
    await settle()
    const afterCancel = vi.mocked(api.getProgress).mock.calls.length
    await advance(9000)
    expect(vi.mocked(api.getProgress).mock.calls.length).toBe(afterCancel)
    wrapper.unmount()
  })

  it('离开页面（unmount）后轮询停止', async () => {
    keepRunning()
    const wrapper = mountView()
    await settle()
    await upload(wrapper)
    await fillMapping(wrapper)
    await wrapper.find('.btn-next').trigger('click')
    await settle()

    const clearSpy = vi.spyOn(globalThis, 'clearInterval')
    const before = vi.mocked(api.getProgress).mock.calls.length
    wrapper.unmount()
    expect(clearSpy).toHaveBeenCalled()
    await advance(9000)
    expect(vi.mocked(api.getProgress).mock.calls.length).toBe(before)
    clearSpy.mockRestore()
  })

  it('必填列未映射时「下一步」禁用；改映射后重跑不需重新上传', async () => {
    keepRunning()
    const wrapper = mountView()
    await settle()
    await upload(wrapper)

    expect(wrapper.find('.btn-next').attributes('disabled')).toBeDefined()
    await fillMapping(wrapper)
    expect(wrapper.find('.btn-next').attributes('disabled')).toBeUndefined()

    await wrapper.find('.btn-next').trigger('click')
    await settle()
    expect(vi.mocked(api.submitFieldMap)).toHaveBeenCalledTimes(1)

    await wrapper.find('.btn-back-mapping').trigger('click')
    await settle()
    expect(wrapper.text()).toContain('步骤 2')
    await wrapper.find('.btn-next').trigger('click')
    await settle()

    expect(vi.mocked(api.submitFieldMap)).toHaveBeenCalledTimes(2)
    expect(vi.mocked(api.createTask)).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('17 成功 / 3 失败与错误清单：展开后逐行显示 3 条失败明细（行号/字段/原因）', async () => {
    const wrapper = mountView()
    await settle()
    await upload(wrapper)
    await fillMapping(wrapper)
    await wrapper.find('.btn-next').trigger('click')
    await settle()
    await advance(3000)
    await advance(3000)
    await settle()

    expect(wrapper.text()).toContain('成功 17 行')
    expect(wrapper.text()).toContain('失败 3 行')

    await wrapper.find('.btn-show-errors').trigger('click')
    await settle()

    expect(wrapper.text()).toContain('失败明细 3 条 / 结果页失败行数 3')
    expect(wrapper.text()).toContain('18')
    expect(wrapper.text()).toContain('originUrl')
    expect(wrapper.text()).toContain('出处缺失')
    const failedCall = vi.mocked(api.getRows).mock.calls.find(
      (call) => (call[1] as { status?: string } | undefined)?.status === 'FAILED',
    )
    expect(failedCall).toBeTruthy()
    wrapper.unmount()
  })

  it('FormData 上传进度回调驱动进度显示，不被页面吞掉', async () => {
    const gate: { finish?: () => void } = {}
    vi.mocked(api.createTask).mockImplementation((_form, onProgress) => {
      onProgress?.({ loaded: 40, total: 100 } as never)
      // 先挂起上传，才能在步骤 1 断言进度值；resolve 后才会进入映射步骤
      return new Promise<{ taskId: string; status: string }>((resolve) => {
        gate.finish = () => resolve({ taskId: 'T-1', status: 'MAPPING_REQUIRED' })
      })
    })

    const wrapper = mountView()
    await settle()
    await wrapper.find('.stub-upload').trigger('click')
    await settle()

    expect(wrapper.find('[data-step="upload"]').exists()).toBe(true)
    expect(wrapper.find('.stub-progress').text()).toBe('40')

    gate.finish?.()
    await settle()
    expect(wrapper.text()).toContain('步骤 2')
    wrapper.unmount()
  })

  it('人工补录：出处为空时前端即拦截（不调用 manualEntry），填写出处后才提交', async () => {
    const wrapper = mountView()
    await settle()

    const openButton = wrapper
      .findAll('button')
      .find((button) => button.text().includes('人工补录单条'))
    expect(openButton).toBeTruthy()
    await openButton!.trigger('click')
    await settle()
    expect(wrapper.find('.dialog').exists()).toBe(true)

    await wrapper.find('.btn-submit').trigger('click')
    await settle()
    expect(wrapper.text()).toContain('出处（原文链接）为必填项')
    expect(vi.mocked(api.manualEntry)).not.toHaveBeenCalled()

    await wrapper.findAll('.dialog .input')[0].setValue('https://example.com/post/1')
    await wrapper.find('.btn-submit').trigger('click')
    await settle()
    expect(vi.mocked(api.manualEntry)).toHaveBeenCalledTimes(1)
    expect(vi.mocked(api.manualEntry).mock.calls[0][0].originUrl).toBe(
      'https://example.com/post/1',
    )
    wrapper.unmount()
  })

  it('直接打开 /import/:taskId/rows 可用：进结果态、加载进度与逐行结果、不启动轮询', async () => {
    routeState.params = { taskId: 'T-DIRECT' }
    routeState.fullPath = '/import/T-DIRECT/rows'
    vi.mocked(api.getProgress).mockResolvedValue(task('DONE', 17, 3, 100))

    const wrapper = mountView()
    await settle()

    expect(wrapper.text()).toContain('步骤 4')
    expect(wrapper.text()).toContain('成功 17 行')
    expect(wrapper.text()).toContain('失败 3 行')
    expect(vi.mocked(api.getRows)).toHaveBeenCalledWith(
      'T-DIRECT',
      expect.objectContaining({ page: 1, size: 20 }),
      expect.anything(),
    )

    const before = vi.mocked(api.getProgress).mock.calls.length
    await advance(9000)
    expect(vi.mocked(api.getProgress).mock.calls.length).toBe(before)
    wrapper.unmount()
  })
})
