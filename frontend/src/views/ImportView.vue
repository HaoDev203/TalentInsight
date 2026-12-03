<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import FileUploader from '@/components/FileUploader.vue'
import DataTable from '@/components/DataTable.vue'
import UncomputableHint from '@/components/UncomputableHint.vue'
import FieldMappingPanel from '@/components/FieldMappingPanel.vue'
import ImportErrorTable from '@/components/ImportErrorTable.vue'
import ManualEntryDialog from '@/components/ManualEntryDialog.vue'
import { createTask, getProgress, getRows, submitFieldMap } from '@/api/import'
import type { AxiosProgressEvent, RowQueryParams } from '@/api/import'
import type { PageResult } from '@/api/request'
import { useAsync } from '@/composables/useAsync'
import type { ImportRowResultVO, ImportTaskVO } from '@/types/api.generated'

/**
 * 数据导入四步流程（tasks 6.5.3 / SCN-01 / AC-01~03）。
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

type Step = 'upload' | 'mapping' | 'progress' | 'result'
type UploadStatus = 'idle' | 'uploading' | 'success' | 'error'

interface SystemField {
  key: string
  label: string
  required: boolean
}

const SYSTEM_FIELDS: SystemField[] = [
  { key: 'jobTitle', label: '岗位名称', required: true },
  { key: 'enterpriseName', label: '企业名称', required: true },
  { key: 'originUrl', label: '出处（原文链接）', required: true },
  { key: 'workCity', label: '工作城市', required: false },
  { key: 'jdText', label: '岗位描述', required: false },
]

const STEP_ITEMS: { key: Step; no: string; label: string }[] = [
  { key: 'upload', no: '1', label: '上传' },
  { key: 'mapping', no: '2', label: '字段映射确认' },
  { key: 'progress', no: '3', label: '进度轮询' },
  { key: 'result', no: '4', label: '逐行统计' },
]

const POLL_INTERVAL_MS = 3000
const DONE_STATUSES = new Set(['DONE', 'COMPLETED', 'SUCCESS', 'FINISHED'])
const UNCOMPUTABLE_STATUSES = new Set(['UNCOMPUTABLE', 'FAILED', 'ERROR'])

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
const mapping = ref<Record<string, string>>({})
const mappingError = ref('')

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

const mappingValid = computed(() =>
  SYSTEM_FIELDS.filter((field) => field.required).every(
    (field) => Boolean(mapping.value[field.key]),
  ),
)

const successText = computed(() => (task.value ? task.value.success : '—'))
const failedText = computed(() => (task.value ? task.value.failed : '—'))
const uncomputableReason = computed(() => {
  const current = task.value
  if (!current) return null
  if (
    UNCOMPUTABLE_STATUSES.has(current.status.toUpperCase()) ||
    (current.reason && current.total === 0)
  ) {
    return current.reason || '任务未产出可统计结果'
  }
  return null
})

const rowColumns = [
  { key: 'rowNo', label: '行号', sortable: true },
  { key: 'status', label: '状态', sortable: true },
  { key: 'errorField', label: '错误字段' },
  { key: 'reason', label: '原因' },
]

const rowRows = computed<Record<string, unknown>[]>(() =>
  (rowsState.value.data?.list ?? []).map((row) => ({
    rowNo: row.rowNo,
    status: row.status === 'SUCCESS' ? '成功' : row.status === 'FAILED' ? '失败' : row.status,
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
  if (!taskId.value || step.value !== 'progress') return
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
  if (!DONE_STATUSES.has(current.status.toUpperCase())) return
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

async function onUpload(selected: File): Promise<void> {
  file.value = selected
  uploadStatus.value = 'uploading'
  uploadProgress.value = 0
  uploadError.value = ''
  rejectReason.value = ''
  mappingError.value = ''

  // createTask 收 multipart/form-data，不设 Content-Type；进度回调原样透传给 axios
  const form = new FormData()
  form.append('file', selected)
  form.append('sourceChannel', '文件导入')
  form.append('collectedAt', new Date().toISOString().slice(0, 10))

  try {
    const created = await createTask(form, (event: AxiosProgressEvent) => {
      if (event.total && event.total > 0) {
        uploadProgress.value = Math.round((event.loaded / event.total) * 100)
      }
    })
    taskId.value = created.taskId
    uploadStatus.value = 'success'
    step.value = 'mapping'
  } catch (err) {
    uploadStatus.value = 'error'
    uploadError.value = err instanceof Error ? err.message : '上传失败'
  }
}

function onReject(payload: { file: File; reason: string }): void {
  // 类型 / 大小由 FileUploader 在浏览器端拦截，这里只呈现原因，不重复校验
  rejectReason.value = payload.reason
  uploadStatus.value = 'error'
  uploadError.value = payload.reason
}

async function confirmMapping(): Promise<void> {
  if (!mappingValid.value || !taskId.value) return
  mappingError.value = ''
  const mappings = Object.entries(mapping.value)
    .filter(([, sourceColumn]) => Boolean(sourceColumn))
    .map(([targetField, sourceColumn]) => ({ sourceColumn, targetField }))

  try {
    const current = await submitFieldMap(taskId.value, { mappings })
    task.value = current
    if (DONE_STATUSES.has(current.status.toUpperCase())) {
      step.value = 'result'
      loadResult()
      return
    }
    step.value = 'progress'
    startPolling()
  } catch (err) {
    mappingError.value = err instanceof Error ? err.message : '提交字段映射失败'
  }
}

/** 返回映射步骤只重新提交 field-map，保留已上传文件与 taskId。 */
function backToMapping(): void {
  stopPolling()
  progressAsync.cancel()
  showErrors.value = false
  step.value = 'mapping'
}

function toggleErrors(): void {
  showErrors.value = !showErrors.value
  if (!showErrors.value || errorRowsState.value.data !== null || !taskId.value) return
  void errorRowsAsync.run({
    page: 1,
    size: Math.max(typeof task.value?.failed === 'number' ? task.value.failed : 0, rowSize.value, 1),
    status: 'FAILED',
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
        四步流程：上传 → 字段映射确认 → 进度轮询（每 3 秒，可取消）→ 逐行统计。
      </p>
    </header>

    <ol class="steps" aria-label="导入步骤">
      <li
        v-for="item in STEP_ITEMS"
        :key="item.key"
        class="step-item"
        :class="{ 'step-item--active': step === item.key }"
      >
        <span class="step-no">{{ item.no }}</span>{{ item.label }}
      </li>
    </ol>

    <ManualEntryDialog v-model="manualOpen" @submitted="onManualSubmitted" />

    <div class="step-body">
      <!-- 步骤 1：上传 -->
      <section v-if="step === 'upload'" class="block" data-step="upload">
        <h3 class="block-title">步骤 1 · 上传文件</h3>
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
        <div class="actions">
          <button type="button" class="btn-secondary" @click="manualOpen = true">
            人工补录单条
          </button>
        </div>
        <p v-if="manualNotice" class="notice">{{ manualNotice }}</p>
      </section>

      <!-- 步骤 2：字段映射确认 -->
      <section v-else-if="step === 'mapping'" class="block" data-step="mapping">
        <h3 class="block-title">步骤 2 · 字段映射确认</h3>
        <p class="hint">
          任务 <code>{{ taskId }}</code> 已受理。确认系统列与表头的对应关系后再提交；
          改映射后重跑不会重新上传文件。
        </p>
        <FieldMappingPanel v-model="mapping" :fields="SYSTEM_FIELDS" />
        <p v-if="mappingError" class="error-note">字段映射提交失败：{{ mappingError }}</p>
        <div class="actions">
          <button
            type="button"
            class="btn-next"
            :disabled="!mappingValid"
            @click="confirmMapping"
          >
            下一步
          </button>
          <span v-if="!mappingValid" class="action-note">必填列未映射时不可继续。</span>
        </div>
      </section>

      <!-- 步骤 3：进度轮询 -->
      <section v-else-if="step === 'progress'" class="block" data-step="progress">
        <h3 class="block-title">步骤 3 · 进度轮询（每 3 秒刷新，可取消）</h3>
        <p class="progress-line">
          当前进度 {{ task?.progress ?? '—' }}%；成功 {{ successText }} 行 / 失败
          {{ failedText }} 行。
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
          <button type="button" class="btn-secondary btn-back-mapping" @click="backToMapping">
            返回修改映射（不重新上传）
          </button>
        </div>
        <p v-if="pollingCancelled" class="notice">
          已取消轮询。返回修改映射后可重新提交，无需重新上传文件。
        </p>
      </section>

      <!-- 步骤 4：逐行统计与结果 -->
      <section v-else class="block" data-step="result">
        <h3 class="block-title">步骤 4 · 逐行统计与结果</h3>

        <UncomputableHint v-if="uncomputableReason" :reason="uncomputableReason" />
        <div v-else class="summary">
          <p class="summary-line">成功 {{ successText }} 行 / 失败 {{ failedText }} 行</p>
          <p class="hint">
            任务 <code>{{ taskId }}</code> 共 {{ task?.total ?? '—' }} 行；统计取自任务进度接口，
            未返回时不以零值占位。
          </p>
        </div>

        <div class="actions">
          <button type="button" class="btn-show-errors" @click="toggleErrors">
            查看失败清单（{{ failedText }} 条）
          </button>
          <button type="button" class="btn-secondary btn-back-mapping" @click="backToMapping">
            返回修改映射（不重新上传）
          </button>
          <button type="button" class="btn-secondary" @click="manualOpen = true">
            人工补录单条
          </button>
          <label class="filter">
            状态
            <select v-model="rowStatus" class="status-filter" @change="onStatusChange">
              <option value="">全部</option>
              <option value="SUCCESS">成功</option>
              <option value="FAILED">失败</option>
            </select>
          </label>
        </div>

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
.progress-line {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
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

.btn-next,
.btn-cancel-poll,
.btn-show-errors,
.btn-secondary,
.btn-link,
.filter select {
  font: inherit;
  font-size: var(--ti-font-md);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-4);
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
  padding: 0 var(--ti-space-1);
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
