<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import FileUploader from '@/components/FileUploader.vue'
import DataTable from '@/components/DataTable.vue'
import UncomputableHint from '@/components/UncomputableHint.vue'
import FieldMappingPanel from '@/components/FieldMappingPanel.vue'
import ImportErrorTable from '@/components/ImportErrorTable.vue'
import ManualEntryDialog from '@/components/ManualEntryDialog.vue'
import { createTask, getProgress, getRows, submitFieldMap, suggestFieldMap } from '@/api/import'
import type { AxiosProgressEvent, RowQueryParams } from '@/api/import'
import type { PageResult } from '@/api/request'
import { useAsync } from '@/composables/useAsync'
import { precheckFile } from '@/utils/filePrecheck'
import type { PrecheckResult } from '@/utils/filePrecheck'
import type {
  FieldMappingSuggestionVO,
  ImportRowResultVO,
  ImportTaskVO,
} from '@/types/api.generated'

/**
 * 数据导入五步流程（tasks 6.5.3 / SCN-01 / AC-01~03）。
 *
 * <p><b>步骤状态留在组件内，路由参数只作初始化</b>：`/import/:taskId/rows` 直接进第 4 步，
 * 完成后也 push 到该可分享 URL；这样「同一个导入任务」的状态不会被拆到两个文件里。
 *
 * <p><b>轮询固定 3 秒且必须可取消</b>：`setInterval` 的 id 由本视图持有，
 * 取消按钮与 `onBeforeUnmount` 都走同一个 `stopPolling()`，不会留下幽灵定时器。
 * 改映射后重跑只重新提交 field-map，保留 `taskId` 与已选文件，不重新上传。
 *
 * <p>统计只认任务进度接口回传的 success / failed；缺失时显示「—」，不拿 0 冒充。
 */

type Step = 'upload' | 'mapping' | 'tagging' | 'progress' | 'result'
type UploadStatus = 'idle' | 'uploading' | 'success' | 'error'

interface SystemField {
  key: string
  label: string
  required: boolean
}

/**
 * 系统列字典：key 必须与后端 `ImportTemplateColumns` 的系统列同名，label 用中文显示名。
 *
 * <p>原实现用的是 `jobTitle / enterpriseName / originUrl` 这套自成一套的命名，
 * 而后端 `HEADER_ALIASES` 收的是 `titleNameRaw / enterpriseNameRaw / sourceUrl`——
 * 提交必被 40001「映射到未知系统列」。必填三项也与后端 `REQUIRED_FIELDS`
 * （`titleNameRaw`/`enterpriseNameRaw`/`workCity`）对齐，前端置灰判据不再比服务端更松。
 */
const SYSTEM_FIELDS: SystemField[] = [
  { key: 'titleNameRaw', label: '职位名称', required: true },
  { key: 'enterpriseNameRaw', label: '企业名称', required: true },
  { key: 'workCity', label: '工作城市', required: true },
  { key: 'sourceUrl', label: '原始链接', required: false },
  { key: 'externalNo', label: '外部编号', required: false },
  { key: 'originalPublishTime', label: '发布时间', required: false },
  { key: 'headcount', label: '招聘人数', required: false },
  { key: 'salaryMin', label: '薪资下限', required: false },
  { key: 'salaryMax', label: '薪资上限', required: false },
  { key: 'education', label: '学历要求', required: false },
  { key: 'experience', label: '经验要求', required: false },
  { key: 'jdText', label: '岗位描述', required: false },
]

const STEP_ITEMS: { key: Step; no: string; label: string }[] = [
  { key: 'upload', no: '1', label: '上传' },
  { key: 'mapping', no: '2', label: '字段映射确认' },
  { key: 'tagging', no: '3', label: '标签映射' },
  { key: 'progress', no: '4', label: '进度轮询' },
  { key: 'result', no: '5', label: '逐行统计' },
]

const POLL_INTERVAL_MS = 3000
/**
 * 终态判定用后端 `ImportTaskState.code()` 的**中文值**（`成功/失败/校验失败`）。
 *
 * <p>原实现写的是 `DONE/COMPLETED/SUCCESS/FINISHED` 这套英文码——后端一个都不返回，
 * 于是轮询**永远不判终态**：任务早已「成功」，界面还在每 3 秒转一圈。
 * 中文码是 DB 存储值，也是 `ck_impt_41` 的取值，不另设英文码（tasks v4.8 Q2 裁决）。
 */
const DONE_STATUSES = new Set(['成功'])
const FAILED_STATUSES = new Set(['失败', '校验失败'])

/** 排序参数随请求回传服务端；DataTable 用 serverSort，不在前端重排当前页。 */
type RowSortQuery = RowQueryParams & { sortField?: string; sortOrder?: string }

const route = useRoute()
const router = useRouter()

const step = ref<Step>('upload')
const taskId = ref<string | null>(null)
const task = ref<ImportTaskVO | null>(null)
const file = ref<File | null>(null)

const uploadProgress = ref(0)
const uploadStatus = ref<UploadStatus>('idle')
const uploadError = ref('')
const rejectReason = ref('')

/**
 * 上传前预校验（6.5.13 裁决，用户需求 2/4）。
 *
 * <p><b>闸门口径</b>：阻断性问题（表头不可解析、必填列缺失、无原始链接/外部编号列）
 * 不发 `createTask`——整批必失败，传上去只会让用户等一轮再看到满屏拒收。
 * 行级问题**不阻断**：后端本来就逐行拒收，用户可以接受部分失败，所以
 * 展示问题清单（行号 + 列名 + 原因）后由用户点「仍要上传」显式确认。
 *
 * <p>预校验本身失败（文件读不出来等）按失败显式呈现，不吞错继续上传。
 */
const prechecking = ref(false)
const precheckResult = ref<PrecheckResult | null>(null)
const mapping = ref<Record<string, string>>({})
const mappingError = ref('')
/** 映射提交中：防重复点击（后端的条件回写闸门是兜底，不该让用户看到一条 40901 提示）。 */
const submitting = ref(false)

/**
 * 字段映射建议（T-05，ai-prompts §5）。
 *
 * <p><b>为什么上传成功后就自动调一次</b>：这一步的价值就是把「逐列手配」变成「确认或微调」。
 * 若只在用户点按钮时才调，绝大多数人会直接手配、功能等于没上线。代价是一次模型调用——
 * 每个导入任务只在上传后调这一次；用同一份文件重跑（`rerunWithSameFile`）会新建任务，
 * 但文件没变、表头没变，直接复用上一轮的建议，不再花一次模型调用。
 *
 * <p><b>失败不影响主流程</b>：模型不可用/超时只会让建议为空并显示原因
 * （后端已经把「不可用」当成独立一态如实回传），用户仍可手配。
 */
const suggestState = ref<FieldMappingSuggestionVO | null>(null)
const suggesting = ref(false)
const suggestError = ref('')

const suggestionHeaders = computed(() => {
  const current = suggestState.value
  if (!current) return []
  const headers = current.suggestions.map((item) => item.sourceColumn)
  for (const header of current.unrecognized) {
    if (!headers.includes(header)) headers.push(header)
  }
  return headers
})
const suggestionModelReason = computed(() => {
  if (suggestError.value) return suggestError.value
  return suggestState.value?.modelReason ?? ''
})

const showErrors = ref(false)
const manualOpen = ref(false)
const manualNotice = ref('')
const pollingCancelled = ref(false)

const rowPage = ref(1)
const rowSize = ref(20)
const rowStatus = ref('')
const rowSort = ref<{ key: string; order: string } | null>(null)

let pollTimer: ReturnType<typeof setInterval> | null = null

const progressAsync = useAsync<ImportTaskVO>((signal) =>
  getProgress(taskId.value as string, signal),
)
const rowsAsync = useAsync<PageResult<ImportRowResultVO>, RowQueryParams>((signal, params) =>
  getRows(taskId.value as string, params ?? {}, signal),
)
const errorRowsAsync = useAsync<PageResult<ImportRowResultVO>, RowQueryParams>((signal, params) =>
  getRows(taskId.value as string, params ?? {}, signal),
)

// 顶层 ref 才能在模板里自动解包；直接写 rowsAsync.state.loading 取到的是 ref 对象
const progressState = progressAsync.state
const rowsState = rowsAsync.state
const errorRowsState = errorRowsAsync.state
const progressIsUncomputable = progressAsync.isUncomputable
const rowsIsUncomputable = rowsAsync.isUncomputable

/**
 * 企业所在省份（建档必填，P-42 裁决）。
 *
 * <p>不加默认值：默认「江苏」会让用户在没注意的情况下把别省企业标成江苏，
 * 而这种错误在结果页只表现为「企业数多了一堆」，看不出是省错了。
 * 空着 + 「下一步」禁用，是把决定明确交回给用户。
 */
const enterpriseProvince = ref('')

const suggestionCities = computed(() => suggestState.value?.cities ?? [])

/**
 * 「下一步」的就绪判据：必填列 + 省份。
 *
 * <p>省份必须算进来：只校验映射会让用户点进下一步、然后在后台线程里逐行「建档失败」，
 * 那时他已经离开这一屏，只会看到满屏红字而不知道是自己省份没选。
 */
const mappingValid = computed(
  () =>
    SYSTEM_FIELDS.filter((field) => field.required).every(
      (field) => Boolean(mapping.value[field.key]),
    ) && Boolean(enterpriseProvince.value),
)

/** 任务是否已到终态（成功 / 失败 / 校验失败）。终态之后**任何回退都没有意义**。 */
const isTerminal = computed(
  () =>
    !!task.value &&
    (DONE_STATUSES.has(task.value.status) || FAILED_STATUSES.has(task.value.status)),
)

/** 手上还有一份文件 = 可以用它重新发起一次导入（新任务），而不是让用户重新选文件。 */
const hasFile = computed(() => file.value !== null)

/**
 * 任务是否仍在执行（后台管道没跑完）。
 *
 * <p>进行中**不允许重跑**：同一份文件建两个任务会并行写同一批 `job_post`，
 * 判重覆盖与逐行结果会互相踩。要重跑，先等它结束（或关掉页面）。
 * `task` 还没取到时按「在跑」处理——宁可拦住，也不要在状态未知时放行。
 */
const isRunning = computed(
  () => !!taskId.value && (!task.value || !isTerminal.value),
)

/** 重跑后的提示（新任务号 + 旧结果仍在历史里）。换文件或重来时清空。 */
const rerunNotice = ref('')

const successText = computed(() => (task.value ? task.value.success : '—'))
const failedText = computed(() => (task.value ? task.value.failed : '—'))

/** 后端回传的整批进度（0~100），驱动步骤 3/4 的进度条；缺失时不冒充 0%。 */
const taskProgressPercent = computed(() => Math.min(100, Math.max(0, task.value?.progress ?? 0)))

/**
 * 部分成功（成功 > 0 且失败 > 0）：这是导入的常态而非异常（判重、缺出处都会拒收部分行），
 * 但对第一次看到「17 成功 3 失败」的用户必须解释这三件事：
 * 拒收的行没有入库（不是延迟）、失败清单里能对上原因、有两条修正路径（重跑判重覆盖 / 人工补录）。
 */
const partialSuccess = computed(
  () =>
    !!task.value &&
    DONE_STATUSES.has(task.value.status) &&
    task.value.success > 0 &&
    task.value.failed > 0,
)
const uncomputableReason = computed(() => {
  const current = task.value
  if (!current) return null
  if (FAILED_STATUSES.has(current.status) || (current.reason && current.total === 0)) {
    return current.reason || '任务未产出可统计结果'
  }
  return null
})

const rowColumns = [
  { key: 'rowNo', label: '行号', sortable: true },
  { key: 'status', label: '状态', sortable: true },
  { key: 'tags', label: '标签' },
  { key: 'errorField', label: '错误字段' },
  { key: 'reason', label: '原因' },
]

/**
 * 标签列的三态显示（v4.91，BI-09）。
 *
 * <p>「未命中」与「未打标」**不能都写成 `—`**：前者是 AI 判过、结论是无关；
 * 后者是 AI 没跑成。用同一个符号会让人把故障当成结论。
 */
function tagText(row: { tagNames?: string | null; tagError?: string | null }): string {
  if (row.tagNames) return row.tagNames.split(',').join('、')
  if (row.tagError) return `未打标：${row.tagError}`
  return '未命中'
}

const rowRows = computed<Record<string, unknown>[]>(() =>
  (rowsState.value.data?.list ?? []).map((row) => ({
    rowNo: row.rowNo,
    // 后端 `RowResult.code()` 就是「成功 / 失败」（DB 存储值、ck_impr_42 的取值），原样显示；
    // 万一是未知值也照原样给出来，不用一个「—」把它吞掉
    status: row.status,
    tags: tagText(row),
    errorField: row.errorField || '—',
    reason: row.reason || '—',
  })),
)
const rowTotal = computed(() => rowsState.value.data?.total)
const errorRows = computed(() => errorRowsState.value.data?.list ?? [])

function buildRowQuery(): RowSortQuery {
  const params: RowSortQuery = { page: rowPage.value, size: rowSize.value }
  if (rowStatus.value) params.status = rowStatus.value
  if (rowSort.value) {
    params.sortField = rowSort.value.key
    params.sortOrder = rowSort.value.order
  }
  return params
}

function loadResult(): void {
  if (!taskId.value) return
  void rowsAsync.run(buildRowQuery())
}

function stopPolling(): void {
  if (pollTimer !== null) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

async function poll(): Promise<void> {
  // 打标与校验同属「校验中」这一段：两条状态下都要继续轮询，否则第 3 步会永远停住
  if (!taskId.value || (step.value !== 'progress' && step.value !== 'tagging')) return
  await progressAsync.run()
  const current = progressAsync.state.value.data
  if (current) applyTask(current)
}

function startPolling(): void {
  stopPolling()
  pollingCancelled.value = false
  void poll()
  pollTimer = setInterval(() => {
    void poll()
  }, POLL_INTERVAL_MS)
}

function applyTask(current: ImportTaskVO): void {
  task.value = current
  // 打标阶段与校验共用「校验中」：一旦进入「待入库/入库中」，说明打标已经结束，
  // 界面从第 3 步切到第 4 步（不是等终态才切，否则第 3 步会一直显示到导入完）
  if (step.value === 'tagging' && current.status !== '校验中' && current.status !== '待校验') {
    step.value = 'progress'
  }
  // 三个终态都要停轮询：只认「成功」时，失败任务会每 3 秒转圈到用户关页面
  if (!DONE_STATUSES.has(current.status) && !FAILED_STATUSES.has(current.status)) return
  stopPolling()
  step.value = 'result'
  loadResult()
  // 结果页有可分享 URL；mock 路由下 push 不改变本视图的步骤状态
  void router.push({
    path: `/import/${encodeURIComponent(taskId.value ?? '')}/rows`,
  })
}

function cancelPolling(): void {
  stopPolling()
  pollingCancelled.value = true
  progressAsync.cancel()
}

/**
 * 上传并建任务。`keepMapping` 决定是否保留已配好的映射与省份：
 *
 * <p>换文件必须清——上一份文件的表头对这份文件未必成立，留着会让「必填列均已映射」
 * 变成一句假话（映射指向的是不存在的表头，提交后整批未识别）。
 * 用同一份文件重跑要保留——用户点重跑就是为了改这几列。
 */
async function createTaskFrom(selected: File, keepMapping: boolean): Promise<void> {
  file.value = selected
  uploadStatus.value = 'uploading'
  uploadProgress.value = 0
  uploadError.value = ''
  rejectReason.value = ''
  mappingError.value = ''
  if (!keepMapping) {
    mapping.value = {}
    // 建议与省份一起清：上一批城市的判断对这份文件未必成立，留着等于替用户确认了一次
    suggestState.value = null
    suggestError.value = ''
    enterpriseProvince.value = ''
  }

  // createTask 收 multipart/form-data，不设 Content-Type；进度回调原样透传给 axios
  const form = new FormData()
  form.append('file', selected)
  form.append('sourceChannel', '模板导入')
  form.append('collectedAt', new Date().toISOString().slice(0, 10))

  try {
    const created = await createTask(form, (event: AxiosProgressEvent) => {
      if (event.total && event.total > 0) {
        uploadProgress.value = Math.round((event.loaded / event.total) * 100)
      }
    })
    taskId.value = created.taskId
    // 新任务：上一轮的状态与统计不属于它，不清会让结果区同时显示两个任务的数字
    task.value = null
    uploadStatus.value = 'success'
    rerunNotice.value = keepMapping
      ? `已创建新任务 ${created.taskId}，本轮映射原样带过来；上一轮的导入结果仍保留在历史中。`
      : ''
    step.value = 'mapping'
    // 进映射步骤即取一次建议；不 await，避免模型慢时把上传结果卡在上传步骤
    if (!keepMapping) void loadSuggestion()
  } catch (err) {
    uploadStatus.value = 'error'
    uploadError.value = err instanceof Error ? err.message : '上传失败'
    if (keepMapping) rerunNotice.value = ''
  }
}

/**
 * 上传入口：先预校验再受理。
 *
 * <p>干净文件直接进 `createTaskFrom`（不多一次点击）；有非阻断问题时挂起，
 * 由用户在预校验面板上确认；阻断问题直接拦下并说明整批失败的原因。
 * 预校验按切片异步解析（见 `filePrecheck.ts`），大文件不会长时间占住主线程。
 */
async function onUpload(selected: File): Promise<void> {
  file.value = selected
  precheckResult.value = null
  uploadStatus.value = 'idle'
  uploadError.value = ''
  prechecking.value = true
  try {
    const result = await precheckFile(selected)
    precheckResult.value = result
    if (result.blocking) {
      uploadStatus.value = 'error'
      uploadError.value = `文件预校验未通过：${result.issues[0]?.message ?? '文件无法解析'}`
      return
    }
    if (result.issues.length > 0) {
      // 有行级问题：不自动上传，等用户看过清单后显式确认
      return
    }
    await createTaskFrom(selected, false)
  } catch (err) {
    uploadStatus.value = 'error'
    uploadError.value = `文件预校验失败：${err instanceof Error ? err.message : '文件无法读取'}`
  } finally {
    prechecking.value = false
  }
}

/** 预校验有非阻断问题时的显式确认上传。 */
function confirmUpload(): void {
  if (!file.value || precheckResult.value?.blocking) return
  void createTaskFrom(file.value, false)
}

/**
 * 用**同一份文件**重新发起一次导入（新任务），已配好的映射与省份原样带过去。
 *
 * <p><b>为什么不能「回到上一步再提交」</b>：导入管道在 `PUT /field-map` 那一刻就启动了
 * （`ImportJobRunner` 在后台线程消费），几秒内任务落到终态；状态机只接受
 * 「待校验 → 校验中」一次，回退再提交必然 40901「状态不允许」。想改映射重跑，
 * 唯一合法路径是**建一个新任务**——旧任务和它的逐行结果留在导入历史里。
 *
 * <p>重跑对同一 `source_url` 走判重覆盖（刷新采集时间、不新增帖），不会重复入库。
 */
async function rerunWithSameFile(): Promise<void> {
  if (!file.value || isRunning.value) return
  await createTaskFrom(file.value, true)
}

/** 彻底回到步骤 1：清掉本轮会话状态。历史任务在库里，不受影响。 */
function resetToUpload(): void {
  stopPolling()
  progressAsync.cancel()
  rowsAsync.cancel()
  errorRowsAsync.cancel()
  taskId.value = null
  task.value = null
  file.value = null
  uploadStatus.value = 'idle'
  uploadProgress.value = 0
  uploadError.value = ''
  rejectReason.value = ''
  precheckResult.value = null
  mapping.value = {}
  mappingError.value = ''
  enterpriseProvince.value = ''
  suggestState.value = null
  suggestError.value = ''
  pollingCancelled.value = false
  showErrors.value = false
  rerunNotice.value = ''
  step.value = 'upload'
  void router.push({ path: '/import' })
}

/**
 * 取一次映射建议，并把「确定的」部分预填进映射表。
 *
 * <p><b>只预填 `完全匹配 / 语义匹配`</b>：`待确认` 是模型自己拿不准的标记，
 * 填进下拉等于替用户做了他没做的决定；错误映射会直接写进来源三要素，
 * 而那种错误在页面上看不出来（ai-prompts §5 末段）。
 *
 * <p>预填不覆盖用户已经选过的项：重试建议时不能把人工校正冲掉。
 */
async function loadSuggestion(): Promise<void> {
  if (!taskId.value || suggesting.value) return
  suggesting.value = true
  suggestError.value = ''
  try {
    const batch = await suggestFieldMap(taskId.value)
    suggestState.value = batch
    const next = { ...mapping.value }
    for (const item of batch.suggestions) {
      if (item.matchType === '待确认') continue
      if (!next[item.targetField]) next[item.targetField] = item.sourceColumn
    }
    mapping.value = next
  } catch (err) {
    // 拿不到建议不是导入失败：如实说原因，手配照旧可用
    suggestError.value = `未能取得映射建议：${err instanceof Error ? err.message : '请求失败'}；可手动配置`
  } finally {
    suggesting.value = false
  }
}

function onReject(payload: { file: File; reason: string }): void {
  // 类型 / 大小由 FileUploader 在浏览器端拦截，这里只呈现原因，不重复校验
  rejectReason.value = payload.reason
  uploadStatus.value = 'error'
  uploadError.value = payload.reason
}

/**
 * 提交映射 = 启动导入管道。**一个任务只接受一次**，重复提交由后端闸门回 40901。
 *
 * <p>这里先判终态：任务已完成后若还能点到这里（历史页签、浏览器回退缓存），
 * 直接给出「请重新导入」而不是让用户看到一条状态机报错。
 */
async function confirmMapping(): Promise<void> {
  if (!mappingValid.value || !taskId.value) return
  if (isTerminal.value) {
    mappingError.value = '该任务已结束，无法再提交映射。如需重新导入，请点「用同一份文件重跑」或换一份文件。'
    return
  }
  // 防重入：后端已用「待校验 → 校验中」的条件回写做闸门（重复提交回 40901），
  // 这里再拦一层是为了不把一次双击变成一次可见的失败提示——闸门是兜底，不是常态。
  // 注意：哪怕这里漏了，也只会得到一条 40901 提示，不会让同一条管道跑第二遍。
  if (submitting.value) return
  submitting.value = true
  mappingError.value = ''
  const mappings = Object.entries(mapping.value)
    .filter(([, sourceColumn]) => Boolean(sourceColumn))
    .map(([targetField, sourceColumn]) => ({ sourceColumn, targetField }))

  try {
    const current = await submitFieldMap(taskId.value, {
      mappings,
      enterpriseProvince: enterpriseProvince.value,
    })
    task.value = current
    // 提交映射这一步就可能落到终态：解析失败（校验失败）在几毫秒内就回，没必要再进轮询
    if (DONE_STATUSES.has(current.status) || FAILED_STATUSES.has(current.status)) {
      step.value = 'result'
      loadResult()
      return
    }
    // 第 3 步「标签映射」：后端在「校验中」这一段顺带完成打标，
    // 界面先停在这里看进度，进入入库后才切到「进度轮询」
    step.value = 'tagging'
    startPolling()
  } catch (err) {
    mappingError.value = err instanceof Error ? err.message : '提交字段映射失败'
  } finally {
    submitting.value = false
  }
}

function toggleErrors(): void {
  showErrors.value = !showErrors.value
  if (!showErrors.value || errorRowsState.value.data !== null || !taskId.value) return
  void errorRowsAsync.run({
    page: 1,
    size: Math.max(typeof task.value?.failed === 'number' ? task.value.failed : 0, rowSize.value, 1),
    status: '失败',
  })
}

function onRowPageChange(value: number): void {
  rowPage.value = value
  loadResult()
}

function onRowSizeChange(value: number): void {
  rowSize.value = value
  rowPage.value = 1
  loadResult()
}

/** serverSort 下只回传排序参数并重新取数，不在前端重排当前页。 */
function onRowSortChange(value: { key: string; order: string }): void {
  rowSort.value = value
  loadResult()
}

function onStatusChange(): void {
  rowPage.value = 1
  loadResult()
}

function onManualSubmitted(): void {
  manualNotice.value = '补录已提交；后续可在逐行结果中核对。'
}

onMounted(() => {
  const directId = typeof route.params.taskId === 'string' ? route.params.taskId : null
  if (!directId) return
  // 直接访问 /import/:taskId/rows：只渲染结果态，不启动轮询
  taskId.value = directId
  step.value = 'result'
  void (async () => {
    await progressAsync.run()
    const current = progressAsync.state.value.data
    if (current) task.value = current
    loadResult()
  })()
})

onBeforeUnmount(() => {
  stopPolling()
  progressAsync.cancel()
  rowsAsync.cancel()
  errorRowsAsync.cancel()
})
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">数据导入</h2>
      <p class="subtitle">
        五步流程：上传 → 字段映射确认 → 标签映射 → 进度轮询（每 3 秒，可取消）→ 逐行统计。
      </p>
    </header>

    <ol class="steps" aria-label="导入步骤">
      <li
        v-for="item in STEP_ITEMS"
        :key="item.key"
        class="step-item"
        :class="{
          'step-item--active': step === item.key,
          'step-item--done': isTerminal && step !== item.key,
        }"
        :aria-current="step === item.key ? 'step' : undefined"
      >
        <span class="step-no">{{ item.no }}</span>{{ item.label }}
      </li>
    </ol>
    <p v-if="isTerminal" class="steps-note">
      本次导入已结束。步骤条不能回退重跑——后端一个任务只接受一次映射提交；
      要继续导入，请在下方选择「用同一份文件重跑」或「换一份文件」。
    </p>

    <ManualEntryDialog v-model="manualOpen" @submitted="onManualSubmitted" />

    <div class="step-body">
      <!-- 步骤 1：上传 -->
      <section v-if="step === 'upload'" class="block" data-step="upload">
        <h3 class="block-title">步骤 1：上传文件</h3>
        <FileUploader
          v-model="file"
          :progress="uploadProgress"
          :status="uploadStatus"
          :error-text="uploadError"
          @upload="onUpload"
          @retry="onUpload"
          @reject="onReject"
        />
        <p v-if="rejectReason" class="error-note">文件未通过前端校验：{{ rejectReason }}</p>

        <p v-if="prechecking" class="state">正在预校验文件（解析表头与逐行检查）…</p>

        <section
          v-else-if="precheckResult"
          class="precheck"
          data-test="precheck-panel"
          :class="{ 'precheck--blocking': precheckResult.blocking }"
        >
          <p class="precheck-summary">
            <template v-if="precheckResult.blocking">预校验未通过（整批会失败）：</template>
            <template v-else-if="precheckResult.issues.length > 0">
              预校验发现以下问题：
            </template>
            <template v-else>预校验通过：</template>
            解析出 {{ precheckResult.headers.length }} 列表头、
            {{ precheckResult.totalRows }} 行数据。
          </p>

          <ul v-if="precheckResult.issues.length > 0" class="precheck-issues">
            <li
              v-for="(issue, index) in precheckResult.issues"
              :key="index"
              class="precheck-issue"
              :class="`precheck-issue--${issue.severity}`"
            >
              <template v-if="issue.rowNo !== null">
                第 {{ issue.rowNo }} 行<template v-if="issue.column">「{{ issue.column }}」</template>：{{ issue.message }}
              </template>
              <template v-else>{{ issue.message }}</template>
            </li>
          </ul>
          <p v-if="precheckResult.issuesTruncated" class="hint">
            问题较多，仅显示前 {{ precheckResult.issues.length }} 条；建议修正文件后重新选择。
          </p>

          <p
            v-if="precheckResult.duplicateUrls.length > 0"
            class="hint precheck-dups"
          >
            发现 {{ precheckResult.duplicateUrls.length }} 组重复的原始链接（如
            {{ precheckResult.duplicateUrls[0].url }}，出现在第
            {{ precheckResult.duplicateUrls[0].rowNos.join('、') }} 行）：
            同一链接按「来源渠道 + 原始链接」判重，上传后只保留一条最新记录，不会重复入库。
          </p>

          <div
            v-if="!precheckResult.blocking && precheckResult.issues.length > 0"
            class="actions"
          >
            <button type="button" class="btn-next" data-test="btn-confirm-upload" @click="confirmUpload">
              仍要上传
            </button>
            <span class="action-note">
              有问题的行会被后端逐行拒收（不入库），其余行正常导入；也可修正文件后重新选择。
            </span>
          </div>
        </section>

        <div class="actions">
          <button type="button" class="btn-secondary" @click="manualOpen = true">
            人工补录单条
          </button>
        </div>
        <p v-if="manualNotice" class="notice">{{ manualNotice }}</p>
      </section>

      <!-- 步骤 2：字段映射确认 -->
      <section v-else-if="step === 'mapping'" class="block" data-step="mapping">
        <h3 class="block-title">步骤 2：字段映射确认</h3>
        <p class="hint">
          任务 <code>{{ taskId }}</code> 已受理。确认系统列与表头的对应关系后再提交；
          提交后导入立即开始，一个任务只接受一次提交。
        </p>
        <FieldMappingPanel
          v-model="mapping"
          v-model:province="enterpriseProvince"
          :fields="SYSTEM_FIELDS"
          :initial-headers="suggestionHeaders"
          :suggestions="suggestState?.suggestions ?? []"
          :unrecognized="suggestState?.unrecognized ?? []"
          :model-reason="suggestionModelReason"
          :suggesting="suggesting"
          :cities="suggestionCities"
          @suggest="loadSuggestion"
        />
        <p v-if="mappingError" class="error-note">字段映射提交失败：{{ mappingError }}</p>
        <div class="actions">
          <button
            type="button"
            class="btn-next"
            :disabled="!mappingValid || submitting"
            @click="confirmMapping"
          >
            {{ submitting ? '提交中…' : '下一步' }}
          </button>
          <span v-if="submitting" class="action-note">正在提交映射，请勿重复点击。</span>
          <span v-else-if="!mappingValid" class="action-note">
            必填列未映射或未选择企业省份时不可继续。
          </span>
        </div>
        <p v-if="rerunNotice" class="notice">{{ rerunNotice }}</p>
        <p v-else-if="precheckResult && precheckResult.duplicateUrls.length > 0" class="hint">
          本批文件含 {{ precheckResult.duplicateUrls.length }} 组重复的原始链接；入库按
          「来源渠道 + 原始链接」判重覆盖（BI-02），同一链接只保留一条最新记录，不会重复入库。
        </p>
      </section>

      <!-- 步骤 3：标签映射（v4.91 新增，REQ-50） -->
      <section v-else-if="step === 'tagging'" class="block" data-step="tagging">
        <h3 class="block-title">步骤 3：标签映射</h3>
        <div
          class="task-progress"
          role="progressbar"
          data-test="task-progress"
          :aria-valuenow="taskProgressPercent"
          aria-valuemin="0"
          aria-valuemax="100"
        >
          <div class="task-progress-fill" :style="{ width: `${taskProgressPercent}%` }" />
        </div>
        <p class="progress-line">
          后端状态「{{ task?.status ?? '—' }}」，进度 {{ task?.progress ?? '—' }}%；
          正在识别本批岗位的技能标签（共 {{ task?.total ?? '—' }} 行）。
        </p>
        <p class="hint">
          只从「启用的外部技能标签」里选：命中就随帖子一起入库，不符合的不打标。
          候选集当前覆盖软件、数据、人工智能、云计算四个方向，其余岗位会显示「未命中」。
        </p>
        <p class="hint">
          模型不可用不会中断导入——这些行会在逐行统计里标成「未打标」并写明原因，
          与「未命中」是两回事。
        </p>

        <p v-if="progressState.loading" class="state">正在识别标签…</p>
        <p v-else-if="progressState.error" class="error-note">
          进度获取失败：{{ progressState.error }}
          <button type="button" class="btn-link" @click="poll">重试</button>
        </p>

        <div class="actions">
          <button type="button" class="btn-cancel-poll" @click="cancelPolling">取消轮询</button>
        </div>
      </section>

      <!-- 步骤 4：进度轮询 -->
      <section v-else-if="step === 'progress'" class="block" data-step="progress">
        <h3 class="block-title">步骤 4：进度轮询（每 3 秒刷新，可取消）</h3>
        <div
          class="task-progress"
          role="progressbar"
          data-test="task-progress"
          :aria-valuenow="taskProgressPercent"
          aria-valuemin="0"
          aria-valuemax="100"
        >
          <div class="task-progress-fill" :style="{ width: `${taskProgressPercent}%` }" />
        </div>
        <p class="progress-line">
          后端状态「{{ task?.status ?? '—' }}」，当前进度 {{ task?.progress ?? '—' }}%；
          成功 {{ successText }} 行 / 失败 {{ failedText }} 行。
        </p>
        <p class="hint">轮询间隔固定 3 秒；离开页面或点击取消后立即停止。</p>

        <p v-if="progressState.loading" class="state">正在获取进度…</p>
        <p v-else-if="progressState.error" class="error-note">
          进度获取失败：{{ progressState.error }}
          <button type="button" class="btn-link" @click="poll">重试</button>
        </p>
        <UncomputableHint
          v-else-if="progressIsUncomputable()"
          :reason="progressState.reason"
        />

        <div class="actions">
          <button type="button" class="btn-cancel-poll" @click="cancelPolling">
            取消轮询
          </button>
        </div>
        <p v-if="pollingCancelled" class="notice">
          已取消轮询。任务仍在后台执行、结果照常入库；这里是停止「查看进度」，不是停止导入。
          要看最终结果，可稍后重新进入本页。
        </p>
      </section>

      <!-- 步骤 4：逐行统计与结果 -->
      <section v-else class="block" data-step="result">
        <h3 class="block-title">步骤 5：逐行统计与结果</h3>

        <UncomputableHint v-if="uncomputableReason" :reason="uncomputableReason" />
        <div v-else class="summary">
          <p class="summary-line">成功 {{ successText }} 行 / 失败 {{ failedText }} 行</p>
          <p class="hint">
            任务 <code>{{ taskId }}</code> 共 {{ task?.total ?? '—' }} 行；统计取自任务进度接口，
            未返回时不以零值占位。
          </p>
        </div>
        <p v-if="partialSuccess" class="notice notice--warn" data-test="partial-success">
          本次导入<strong>部分成功</strong>：{{ successText }} 行已入库，{{ failedText }} 行被拒收
          （未入库，不是延迟）。可展开失败清单核对每行的原因；修正后「用同一份文件重跑」——
          同一链接按判重覆盖处理，不会重复入库；个别缺失的信息也可用「人工补录单条」补上。
        </p>

        <div class="actions">
          <button type="button" class="btn-show-errors" @click="toggleErrors">
            查看失败清单（{{ failedText }} 条）
          </button>
          <button
            v-if="hasFile"
            type="button"
            class="btn-secondary btn-rerun"
            :disabled="isRunning"
            @click="rerunWithSameFile"
          >
            用同一份文件重跑
          </button>
          <button type="button" class="btn-secondary btn-restart" @click="resetToUpload">
            {{ hasFile ? '换一份文件' : '重新导入' }}
          </button>
          <button type="button" class="btn-secondary" @click="manualOpen = true">
            人工补录单条
          </button>
          <label class="filter">
            状态
            <select v-model="rowStatus" class="status-filter" @change="onStatusChange">
              <option value="">全部</option>
              <option value="成功">成功</option>
              <option value="失败">失败</option>
            </select>
          </label>
        </div>

        <p v-if="rerunNotice" class="notice">{{ rerunNotice }}</p>
        <p v-else-if="!hasFile" class="action-note">
          本页是直接打开的历史结果，没有源文件；重新导入需重新选择文件。
        </p>
        <p v-else class="action-note">
          重跑会创建<strong>新任务</strong>（本次任务与逐行结果保留在历史里）；同一来源链接按判重覆盖，
          不会重复入库。
        </p>

        <ImportErrorTable
          v-if="showErrors"
          :rows="errorRows"
          :failed-count="task ? task.failed : null"
          :loading="errorRowsState.loading"
          :error="errorRowsState.error"
        />

        <p v-if="rowsState.loading" class="state">正在加载逐行结果…</p>
        <p v-else-if="rowsState.error" class="error-note">
          逐行结果加载失败：{{ rowsState.error }}
          <button type="button" class="btn-link" @click="loadResult">重试</button>
        </p>
        <UncomputableHint v-else-if="rowsIsUncomputable()" :reason="rowsState.reason" />
        <template v-else>
          <p v-if="rowRows.length === 0" class="state">无符合条件数据</p>
          <DataTable
            v-else
            :columns="rowColumns"
            :rows="rowRows"
            :total="rowTotal"
            :page="rowPage"
            :size="rowSize"
            :loading="rowsState.loading"
            :server-sort="true"
            empty-text="无符合条件数据"
            @update:page="onRowPageChange"
            @update:size="onRowSizeChange"
            @sort-change="onRowSortChange"
          >
            <template #actions>
              <button type="button" class="btn-secondary" @click="loadResult">
                刷新逐行结果
              </button>
            </template>
          </DataTable>
        </template>

        <p v-if="manualNotice" class="notice">{{ manualNotice }}</p>
      </section>
    </div>
  </section>
</template>

<style scoped>
.page {
  max-width: var(--ti-content-max-width);
}

.head {
  margin-bottom: var(--ti-space-4);
}

.title {
  margin: 0;
  font-size: var(--ti-font-xl);
}

.subtitle,
.hint,
.notice,
.action-note,
.state,
.progress-line,
.steps-note {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.steps-note {
  margin: 0 0 var(--ti-space-4);
}

.steps {
  display: flex;
  gap: var(--ti-space-2);
  flex-wrap: wrap;
  list-style: none;
  padding: 0;
  margin: 0 0 var(--ti-space-4);
}

.step-item {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-2);
  padding: var(--ti-space-2) var(--ti-space-3);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-sm);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
  background: var(--ti-color-bg-elevated);
}

.step-item--active {
  border-color: var(--ti-color-primary-light);
  background: var(--ti-color-primary-bg);
  color: var(--ti-color-primary);
  font-weight: 600;
}

/* 终态后：走过的步骤淡化，只有当前所在步高亮——流程已经结束，别再暗示可以回退 */
.step-item--done {
  opacity: 0.6;
}

/* 当前步的序号实心：四步里只有一个是「正在做的」，靠底色+实心序号两个通道标出来 */
.step-item--active .step-no {
  background: var(--ti-gradient-brand);
  color: var(--ti-color-text-inverse);
}

.step-no {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 18px;
  height: 18px;
  border-radius: 50%;
  background: var(--ti-color-bg-hover);
  font-size: var(--ti-font-xs);
  font-variant-numeric: tabular-nums;
}

.block {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
}

.block-title {
  margin: 0 0 var(--ti-space-3);
  font-size: var(--ti-font-lg);
}

.summary {
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-info-bg);
}

.summary-line {
  margin: 0;
  font-size: var(--ti-font-lg);
  font-weight: 600;
  color: var(--ti-color-text);
  font-variant-numeric: tabular-nums;
}

.actions {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  flex-wrap: wrap;
  margin-top: var(--ti-space-4);
}

/* 按钮尺寸由 content-pages.css 三类规格统一接管；.filter select 是输入控件，保留自身尺寸 */
.filter select {
  font: inherit;
  font-size: var(--ti-font-md);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-4);
  cursor: pointer;
}

.btn-next,
.btn-cancel-poll,
.btn-show-errors,
.btn-secondary,
.btn-link {
  font: inherit;
  border-radius: var(--ti-radius-sm);
  cursor: pointer;
}

.btn-next {
  color: var(--ti-color-text-inverse);
  background: var(--ti-color-primary);
  border: 1px solid var(--ti-color-primary);
}

.btn-next:disabled,
.btn-secondary:disabled {
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-hover);
  border-color: var(--ti-color-border);
  cursor: not-allowed;
}

.btn-show-errors {
  color: var(--ti-color-text-inverse);
  background: var(--ti-color-primary);
  border: 1px solid var(--ti-color-primary);
}

.btn-cancel-poll,
.btn-secondary {
  color: var(--ti-color-primary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
}

.btn-link {
  color: var(--ti-color-primary);
  background: transparent;
  border: 0;
  text-decoration: underline;
}

.btn-next:focus-visible,
.btn-show-errors:focus-visible,
.btn-cancel-poll:focus-visible,
.btn-secondary:focus-visible,
.btn-link:focus-visible,
.filter select:focus-visible {
  outline: var(--ti-focus-ring-width) solid var(--ti-focus-ring-color);
  outline-offset: var(--ti-focus-ring-offset);
}

.error-note {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-2) var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-danger-bg);
  color: var(--ti-color-danger-text);
  font-size: var(--ti-font-sm);
}

/* 预校验面板：错误红底、通过绿字；阻断态用左边框再强调一层「整批会失败」 */
.precheck {
  margin-top: var(--ti-space-3);
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-success-bg);
  color: var(--ti-color-success-text);
  font-size: var(--ti-font-sm);
}

.precheck--blocking {
  background: var(--ti-color-danger-bg);
  color: var(--ti-color-danger-text);
  border-left: 3px solid var(--ti-color-danger-text);
}

.precheck-summary {
  margin: 0;
  font-weight: 600;
}

.precheck-issues {
  margin: var(--ti-space-2) 0 0;
  padding: 0;
  list-style: none;
}

.precheck-issue {
  padding: var(--ti-space-1) 0;
  line-height: var(--ti-line-normal);
}

.precheck-issue--error {
  color: var(--ti-color-danger-text);
}

.precheck-issue--warning {
  color: var(--ti-color-warning-text);
}

.precheck-dups {
  margin-top: var(--ti-space-2);
  color: var(--ti-color-text-secondary);
}

/* 部分成功提示：不是成功也不是失败，用警示底色与两个终态区分开 */
.notice--warn {
  padding: var(--ti-space-2) var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-warning-bg);
  color: var(--ti-color-warning-text);
}

/* 任务进度条：后端 progress 是唯一口径，条宽与 aria 值同源 */
.task-progress {
  margin-top: var(--ti-space-3);
  height: 8px;
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-hover);
  overflow: hidden;
}

.task-progress-fill {
  height: 100%;
  background: var(--ti-gradient-brand);
  transition: width var(--ti-motion-fast) linear;
}

.filter {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-2);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.filter select {
  color: var(--ti-color-text);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
}

.state {
  margin-top: var(--ti-space-4);
  text-align: center;
  color: var(--ti-color-text-disabled);
}

code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--ti-font-xs);
  background: var(--ti-color-bg-hover);
  padding: 1px 4px;
  border-radius: var(--ti-radius-sm);
}
</style>
