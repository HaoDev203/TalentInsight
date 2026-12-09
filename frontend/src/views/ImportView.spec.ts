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
  suggestFieldMap: vi.fn(),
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

/**
 * 与 5.8.2 的 ImportFlowIT 对齐：20 行、17 入库、3 行缺出处被拒。
 *
 * <p>状态值用后端 `RowResult.code()` 的中文码（`成功 / 失败`，即 `ck_impr_42` 的取值）：
 * 原用例喂的是 `SUCCESS / FAILED`，而生产从不返回这两个值——等于用一套生产不存在的数据
 * 去证明页面「能识别状态」（2026-12-06 核查发现的假绿形态）。
 */
const ALL_ROWS = [
  ...Array.from({ length: 17 }, (_, i) => ({
    rowNo: i + 1,
    status: '成功',
    errorField: '',
    reason: '',
  })),
  { rowNo: 18, status: '失败', errorField: 'sourceUrl', reason: '缺少原始出处' },
  { rowNo: 19, status: '失败', errorField: 'sourceUrl', reason: '缺少原始出处' },
  { rowNo: 20, status: '失败', errorField: 'sourceUrl', reason: '缺少原始出处' },
]
const FAILED_ROWS = ALL_ROWS.filter((row) => row.status === '失败')

function task(status: string, success: number, failed: number, progress: number) {
  return { taskId: 'T-1', status, total: 20, success, failed, progress, reason: '' }
}

/** FileUploader 的替身：保留 upload / retry 事件契约，并暴露页面透传的进度值。 */
const FileUploaderStub = defineComponent({
  name: 'FileUploader',
  props: { progress: { type: Number, default: 0 } },
  emits: ['upload', 'retry', 'reject', 'update:modelValue'],
  setup(props, { emit }) {
    // 干净文件：表头全部命中别名、数据行齐全——预校验通过，直接走自动上传主线。
    // 注意 File 的多段内容是直接拼接的，行间必须自己带 '\n'（jsdom 与浏览器一致）
    const makeFile = () =>
      new File(
        [
          '职位名称,企业名称,工作城市,原始链接,职位描述\nJava 开发,某科技,南京,https://example.com/jobs/1,负责后端开发',
        ],
        'posts.csv',
        { type: 'text/csv' },
      )
    // 阻断文件：表头无法命中任何必填列 → 整批必失败，不得发起 createTask
    const makeBlockingFile = () =>
      new File(['A,B,C\n1,2,3'], 'broken.csv', { type: 'text/csv' })
    // 非阻断文件：行级问题（企业名称空）+ 重复链接，但必填列齐备
    const makeIssuesFile = () =>
      new File(
        [
          '职位名称,企业名称,工作城市,原始链接,职位描述\nJava 开发,,南京,https://a.com/1,开发\n前端开发,某科技,苏州,https://a.com/1,开发',
        ],
        'issues.csv',
        { type: 'text/csv' },
      )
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
          {
            type: 'button',
            class: 'stub-upload-blocking',
            onClick: () => emit('upload', makeBlockingFile()),
          },
          '上传坏文件',
        ),
        h(
          'button',
          {
            type: 'button',
            class: 'stub-upload-issues',
            onClick: () => emit('upload', makeIssuesFile()),
          },
          '上传带问题的文件',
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
/** 建任务次数：重跑要拿到**新**任务号，固定 'T-1' 会让「换任务」这件事在测试里不成立。 */
let createCalls = 0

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

/**
 * 登记三条表头、填满三个必填系统列，并选定企业省份。
 *
 * <p>省份自 v4.85 起也是「下一步」的就绪条件之一（导入时要按省份 + 城市给未建档企业建档），
 * 所以这个辅助函数必须一并选中——只填映射会让所有后续用例卡在被禁用的按钮上，
 * 而失败信息是「点不动」，与真实原因（没选省份）隔了一层。
 */
async function fillMapping(wrapper: VueWrapper): Promise<void> {
  await wrapper.find('.header-input').setValue('职位名称,企业名称,工作城市')
  await wrapper.find('.btn-add-headers').trigger('click')
  await settle()
  await wrapper.find('select[data-field="titleNameRaw"]').setValue('职位名称')
  await wrapper.find('select[data-field="enterpriseNameRaw"]').setValue('企业名称')
  await wrapper.find('select[data-field="workCity"]').setValue('工作城市')
  await wrapper.find('select[data-field="enterpriseProvince"]').setValue('江苏')
  await settle()
}

/** 让轮询永不进入完成态，专用于间隔 / 取消 / unmount 三个用例。 */
function keepRunning(): void {
  vi.mocked(api.getProgress).mockImplementation(async (id) => ({
    ...task('校验中', 0, 0, 30),
    taskId: id,
  }))
}

beforeEach(() => {
  pinia = createPinia()
  setActivePinia(pinia)
  vi.clearAllMocks()
  vi.useFakeTimers()
  progressCalls = 0
  createCalls = 0
  routeState.params = {}
  routeState.query = {}
  routeState.fullPath = '/import'

  vi.mocked(api.createTask).mockImplementation(async (_form, onProgress) => {
    // 进度回调必须由页面透传到 api，这里主动触发一次以验证它没被吞掉
    onProgress?.({ loaded: 40, total: 100 } as never)
    createCalls += 1
    // 每次建任务都给新号：重跑是「新任务」，沿用 'T-1' 等于假装两张任务是一张
    return { taskId: `T-${createCalls}`, status: '待校验' }
  })
  vi.mocked(api.submitFieldMap).mockResolvedValue(task('校验中', 0, 0, 0))
  vi.mocked(api.getProgress).mockImplementation(async (id) => {
    progressCalls += 1
    return progressCalls < 3
      ? { ...task('校验中', 0, 0, progressCalls * 30), taskId: id }
      : { ...task('成功', 17, 3, 100), taskId: id }
  })
  vi.mocked(api.getRows).mockImplementation(async (_id, params) => {
    const list = params?.status === '失败' ? FAILED_ROWS : ALL_ROWS
    return { list, total: String(list.length), page: params?.page ?? 1, size: params?.size ?? 20 }
  })
  vi.mocked(api.manualEntry).mockResolvedValue({ postId: 'P-1', snapshotVersion: 1 })
  // 默认「没有任何建议」：其余用例据此手配映射，不被预填影响
  vi.mocked(api.suggestFieldMap).mockResolvedValue({
    suggestions: [],
    unrecognized: [],
    modelReason: '',
    cities: [],
  })
})

afterEach(() => {
  vi.useRealTimers()
})

describe('6.5.1 数据导入五步流程', () => {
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

    expect(wrapper.text()).toContain('步骤 5')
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

  it('任务进入终态后不再提供回退入口：只有「重跑」与「换文件」两个出口', async () => {
    keepRunning()
    const wrapper = mountView()
    await settle()
    await upload(wrapper)

    // 必填列没配齐时「下一步」不可点（闸门在页面，不在用户记忆里）
    expect(wrapper.find('.btn-next').attributes('disabled')).toBeDefined()

    // 进行中：只能取消轮询，不能回退去改映射（回退后提交必然撞状态机）
    await fillMapping(wrapper)
    await wrapper.find('.btn-next').trigger('click')
    await settle()
    expect(wrapper.text()).toContain('步骤 3')
    expect(wrapper.find('.btn-back-mapping').exists()).toBe(false)

    // 跑到终态：结果页同样没有回退入口，改为明确的两个出口
    vi.mocked(api.getProgress).mockResolvedValue({ ...task('成功', 17, 3, 100), taskId: 'T-1' })
    await advance(3000)
    await settle()

    expect(wrapper.text()).toContain('步骤 5')
    expect(wrapper.find('.btn-back-mapping').exists()).toBe(false)
    expect(wrapper.text()).toContain('本次导入已结束')
    expect(wrapper.text()).toContain('用同一份文件重跑')
    expect(wrapper.find('.btn-rerun').attributes('disabled')).toBeUndefined()
    wrapper.unmount()
  })

  it('「用同一份文件重跑」= 新建任务，映射与省份原样带过去（不重传文件）', async () => {
    const wrapper = mountView()
    await settle()
    await upload(wrapper)
    await fillMapping(wrapper)
    await wrapper.find('.btn-next').trigger('click')
    await settle()
    await advance(3000)
    await advance(3000)
    await settle()
    expect(wrapper.text()).toContain('步骤 5')

    await wrapper.find('.btn-rerun').trigger('click')
    await settle()

    // 重跑必须新建任务：旧任务已到终态，状态机不允许再提交
    expect(vi.mocked(api.createTask)).toHaveBeenCalledTimes(2)
    expect(wrapper.text()).toContain('步骤 2')
    expect(wrapper.text()).toContain('已创建新任务 T-2')
    // 文件没变，映射与省份留着，用户直接就能再提交
    expect(wrapper.find('.btn-next').attributes('disabled')).toBeUndefined()

    await wrapper.find('.btn-next').trigger('click')
    await settle()
    expect(vi.mocked(api.submitFieldMap)).toHaveBeenLastCalledWith(
      'T-2',
      expect.objectContaining({ enterpriseProvince: '江苏' }),
    )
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
    expect(wrapper.text()).toContain('sourceUrl')
    expect(wrapper.text()).toContain('缺少原始出处')
    const failedCall = vi.mocked(api.getRows).mock.calls.find(
      (call) => (call[1] as { status?: string } | undefined)?.status === '失败',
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

  it('上传渠道与映射键用后端口径：sourceChannel=模板导入、targetField 是系统列名', async () => {
    const wrapper = mountView()
    await settle()
    await upload(wrapper)

    // ① 渠道：B.8 枚举只有「模板导入」等 7 值，「文件导入」是功能模块名不是枚举值
    const form = vi.mocked(api.createTask).mock.calls[0][0] as FormData
    expect(form.get('sourceChannel')).toBe('模板导入')

    await fillMapping(wrapper)
    await wrapper.find('.btn-next').trigger('click')
    await settle()

    // ② 映射键必须与后端 `HEADER_ALIASES` 的系统列同名，否则 40001「映射到未知系统列」
    const [, request] = vi.mocked(api.submitFieldMap).mock.calls[0]
    expect(request.mappings.map((item) => item.targetField).sort()).toEqual([
      'enterpriseNameRaw',
      'titleNameRaw',
      'workCity',
    ])
    wrapper.unmount()
  })

  it('任务失败终态也停轮询并进结果页（不每 3 秒转圈到关页面）', async () => {
    const wrapper = mountView()
    await settle()
    await upload(wrapper)
    await fillMapping(wrapper)

    vi.mocked(api.submitFieldMap).mockResolvedValue({ ...task('失败', 0, 0, 0), reason: '模板无法解析' })
    await wrapper.find('.btn-next').trigger('click')
    await settle()

    expect(wrapper.text()).toContain('步骤 5')
    expect(wrapper.text()).toContain('模板无法解析')

    const before = vi.mocked(api.getProgress).mock.calls.length
    await advance(9000)
    expect(vi.mocked(api.getProgress).mock.calls.length).toBe(before)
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
    vi.mocked(api.getProgress).mockResolvedValue(task('成功', 17, 3, 100))

    const wrapper = mountView()
    await settle()

    expect(wrapper.text()).toContain('步骤 5')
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

/**
 * 6.5.4 字段映射建议（T-05，ai-prompts §5）。
 *
 * <p>断言的是「该出现什么」而不是「不该出现什么」：
 * ① 建议端点真被调用（否则整个 AI 环节等于没接上，而页面看上去仍然能用）；
 * ② 确定项预填进下拉；③ `待确认` **不**预填但仍被列出来交人工；
 * ④ 模型不可用的原因如实呈现——沉默的空面板会让人以为「这文件没有可映射的表头」。
 */
describe('6.5.4 字段映射建议（T-05）', () => {
  it('上传后取建议：确定项预填、待确认不预填、模型原因如实显示', async () => {
    const requireSuggestion = vi.fn()
    vi.mocked(api.suggestFieldMap).mockImplementation(async (id) => {
      requireSuggestion(id)
      return {
        suggestions: [
          {
            sourceColumn: '职位名称',
            targetField: 'titleNameRaw',
            matchType: '完全匹配',
            confidence: 1,
            reason: '',
          },
          {
            sourceColumn: '公司名称',
            targetField: 'enterpriseNameRaw',
            matchType: '语义匹配',
            confidence: 0.82,
            reason: '企业名称的常见写法',
          },
          {
            sourceColumn: '补充说明',
            targetField: 'jdText',
            matchType: '待确认',
            confidence: 0.4,
            reason: '不确定是职位描述还是备注',
          },
        ],
        unrecognized: ['福利待遇'],
        modelReason: '模型不可用，仅给出表头别名匹配：未配置 ti.llm.base-url',
        cities: ['南京', '苏州'],
      }
    })

    const wrapper = mountView()
    await settle()
    await upload(wrapper)

    expect(requireSuggestion).toHaveBeenCalledWith('T-1')

    const valueOf = (field: string) =>
      (wrapper.find(`select[data-field="${field}"]`).element as HTMLSelectElement).value
    expect(valueOf('titleNameRaw')).toBe('职位名称')
    expect(valueOf('enterpriseNameRaw')).toBe('公司名称')
    // 「待确认」不预填：模型自己拿不准的项不能替用户决定
    expect(valueOf('jdText')).toBe('')

    const text = wrapper.text()
    expect(text).toContain('系统给出的对应关系')
    expect(text).toContain('企业名称的常见写法')
    expect(text).toContain('82%')
    expect(text).toContain('仍需人工确认的表头')
    expect(text).toContain('补充说明')
    expect(text).toContain('福利待遇')
    expect(text).toContain('模型不可用')
    // 建议里出现的表头必须进下拉候选，否则「预填了但改不回去」
    expect(text).toContain('已登记表头：职位名称、公司名称、补充说明、福利待遇')
    wrapper.unmount()
  })
})

/**
 * 6.5.5 企业省份与建档提示（P-42 裁决后的前端半边）。
 *
 * <p>断言的是「该出现什么」：① 省份未选时按钮真的是禁用的（不是只画个提示）；
 * ② 提交请求里真的带了 province（少传一个字段，后端会 40001，而界面看起来只是「点了没反应」）；
 * ③ 城市提示给的是可核对的事实，不是一句泛泛的「请注意跨省」。
 */
describe('6.5.5 企业省份与建档提示', () => {
  it('未选省份时「下一步」禁用；选定后提交请求带 enterpriseProvince', async () => {
    keepRunning()
    const wrapper = mountView()
    await settle()
    await upload(wrapper)

    await wrapper.find('.header-input').setValue('职位名称,企业名称,工作城市')
    await wrapper.find('.btn-add-headers').trigger('click')
    await settle()
    await wrapper.find('select[data-field="titleNameRaw"]').setValue('职位名称')
    await wrapper.find('select[data-field="enterpriseNameRaw"]').setValue('企业名称')
    await wrapper.find('select[data-field="workCity"]').setValue('工作城市')
    await settle()

    // 必填列齐了，但省份没选：仍不可继续
    expect(wrapper.find('.btn-next').attributes('disabled')).toBeDefined()

    await wrapper.find('select[data-field="enterpriseProvince"]').setValue('江苏')
    await settle()
    expect(wrapper.find('.btn-next').attributes('disabled')).toBeUndefined()

    await wrapper.find('.btn-next').trigger('click')
    await settle()

    const [, request] = vi.mocked(api.submitFieldMap).mock.calls[0]
    expect(request.enterpriseProvince).toBe('江苏')
    wrapper.unmount()
  })

  it('城市提示列出本批城市，选定省份后写明将记入的省', async () => {
    vi.mocked(api.suggestFieldMap).mockResolvedValue({
      suggestions: [],
      unrecognized: [],
      modelReason: '',
      cities: ['南京', '苏州', '无锡'],
    })

    const wrapper = mountView()
    await settle()
    await upload(wrapper)

    const text = wrapper.text()
    expect(text).toContain('本批 3 个城市')
    expect(text).toContain('南京、苏州、无锡')
    // 未选省份时如实说「尚未选择」，不假装它已经归好省了
    expect(text).toContain('尚未选择')

    await wrapper.find('select[data-field="enterpriseProvince"]').setValue('江苏')
    await settle()
    expect(wrapper.text()).toContain('将全部记为「江苏」')
    wrapper.unmount()
  })
})

describe('6.5.6 提交映射防重入（P-93）', () => {
  /**
   * 双击「下一步」原先会发两次 `PUT /field-map`，后端把同一条管道启动两遍：
   * 两个线程写同一批 `imp_row_result`，后者撞唯一键后把**已经入库的任务**打成「失败」。
   * 后端已加条件回写闸门（重复提交回 40901），前端这一层只为不把双击变成一条失败提示。
   */
  it('提交中再次点击不再发起请求，按钮进入禁用态', async () => {
    keepRunning()
    let release: (value: unknown) => void = () => undefined
    vi.mocked(api.submitFieldMap).mockImplementation(() => new Promise((resolve) => {
      release = resolve as (value: unknown) => void
    }) as never)

    const wrapper = mountView()
    await settle()
    await upload(wrapper)
    await fillMapping(wrapper)

    await wrapper.find('.btn-next').trigger('click')
    await settle()
    expect(vi.mocked(api.submitFieldMap)).toHaveBeenCalledTimes(1)
    expect(wrapper.find('.btn-next').attributes('disabled')).toBeDefined()
    expect(wrapper.text()).toContain('提交中')

    // 第二次点击必须被挡在请求之前
    await wrapper.find('.btn-next').trigger('click')
    await settle()
    expect(vi.mocked(api.submitFieldMap)).toHaveBeenCalledTimes(1)

    release(task('校验中', 0, 0, 0))
    await settle()
    wrapper.unmount()
  })
})

/**
 * 6.5.13 上传前预校验 + 进度可视化 + 部分成功引导（tasks 6.5.13；用户五点需求）。
 *
 * <p>预校验规则本体在 `filePrecheck.ts`（16 例单测），这里只钉**编排行为**：
 * ① 阻断问题不发 `createTask`（整批必失败，传上去只会白等一轮）；
 * ② 行级问题不自动上传，等用户看过「行号 + 列名 + 原因」清单后显式确认；
 * ③ 重复链接的 BI-02 提示要跟着用户走到映射步骤（上传后面板随步骤切换消失，
 *   不带走这条提示，用户到结果页才会突然发现「怎么只有一半行数」）。
 * 预校验是真实执行的（不 mock `filePrecheck`）：stub 文件是真实 CSV 字节，
 * 走的就是切片读取 → 表头解析 → 行校验的完整链路。
 */
describe('6.5.13 上传前预校验与状态可视化', () => {
  it('阻断问题：不发 createTask，面板说明整批失败原因，且没有「仍要上传」出口', async () => {
    const wrapper = mountView()
    await settle()

    await wrapper.find('.stub-upload-blocking').trigger('click')
    await settle()

    expect(wrapper.find('[data-step="upload"]').exists()).toBe(true)
    expect(vi.mocked(api.createTask)).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="precheck-panel"]').exists()).toBe(true)
    expect(wrapper.text()).toContain('缺少必填列')
    expect(wrapper.find('[data-test="btn-confirm-upload"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('行级问题：不自动上传；面板定位到行号；确认后发起 createTask；重复链接提示带入映射步骤', async () => {
    const wrapper = mountView()
    await settle()

    await wrapper.find('.stub-upload-issues').trigger('click')
    await settle()

    expect(vi.mocked(api.createTask)).not.toHaveBeenCalled()
    const panel = wrapper.find('[data-test="precheck-panel"]')
    expect(panel.exists()).toBe(true)
    expect(panel.text()).toContain('第 1 行')
    expect(panel.text()).toContain('企业名称为空')
    // 重复链接是 warning（BI-02 判重覆盖），不与行级错误混在一处，也不阻断
    expect(wrapper.text()).toContain('1 组重复的原始链接')
    expect(wrapper.text()).toContain('不会重复入库')

    await wrapper.find('[data-test="btn-confirm-upload"]').trigger('click')
    await settle()

    expect(vi.mocked(api.createTask)).toHaveBeenCalledTimes(1)
    expect(wrapper.text()).toContain('步骤 2')
    // 面板随步骤切换消失，但 BI-02 提示必须在映射步骤仍可见
    expect(wrapper.find('[data-test="precheck-panel"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('判重覆盖')
    wrapper.unmount()
  })

  it('干净文件预校验通过后自动上传，不加多余点击', async () => {
    const wrapper = mountView()
    await settle()
    await wrapper.find('.stub-upload').trigger('click')
    await settle()
    expect(vi.mocked(api.createTask)).toHaveBeenCalledTimes(1)
    expect(wrapper.text()).toContain('步骤 2')
    wrapper.unmount()
  })

  it('步骤 3/4 有任务进度条：宽度与 aria 值来自后端 progress（30%）', async () => {
    keepRunning()
    const wrapper = mountView()
    await settle()
    await upload(wrapper)
    await fillMapping(wrapper)
    await wrapper.find('.btn-next').trigger('click')
    await settle()

    const bar = wrapper.find('[data-test="task-progress"]')
    expect(bar.exists()).toBe(true)
    expect(bar.attributes('aria-valuenow')).toBe('30')
    expect(wrapper.text()).toContain('后端状态「校验中」')

    // 推进到第 4 步（进度步骤）后进度条仍在，且数值随后端回传更新
    vi.mocked(api.getProgress).mockResolvedValue(task('待入库', 5, 2, 60))
    await advance(3000)
    await settle()
    const barInStep4 = wrapper.find('[data-test="task-progress"]')
    expect(barInStep4.exists()).toBe(true)
    expect(barInStep4.attributes('aria-valuenow')).toBe('60')
    wrapper.unmount()
  })

  it('部分成功（17 成功 / 3 失败）给出解释与两条修正路径（重跑判重覆盖 / 人工补录）', async () => {
    const wrapper = mountView()
    await settle()
    await upload(wrapper)
    await fillMapping(wrapper)
    await wrapper.find('.btn-next').trigger('click')
    await settle()
    await advance(3000)
    await advance(3000)
    await settle()

    const notice = wrapper.find('[data-test="partial-success"]')
    expect(notice.exists()).toBe(true)
    expect(notice.text()).toContain('未入库')
    expect(notice.text()).toContain('判重覆盖')
    expect(notice.text()).toContain('人工补录')
    wrapper.unmount()
  })
})
