<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import {
  ARCHIVE_UNAVAILABLE,
  deriveReportStatus,
  downloadReport,
  generateReport,
  getReportDetail,
  type ReportFormat,
} from '@/api/report'
import type { ReportDetailVO, ReportGenerateVO } from '@/types/api.generated'
import { useAsync } from '@/composables/useAsync'

/**
 * 年度报告（tasks 6.10.2 / SCN-08 / REQ-30~32 / AC-37~39）。
 *
 * <p><b>状态只从详情派生。</b>`POST /report/generate` 返回的是受理号与受理时状态；
 * 能不能下载一律以 `GET /report/{reportYear}` 的 `meta.status`（`deriveReportStatus`）为准，
 * 不拿生成响应当可导出凭证。后端 `ReportState.canExport()` 是单一判据：`已生成` / `数据不完整`
 * 可导出，`生成中` / `失败` 不给下载入口（P-65 ⑤）。
 *
 * <p><b>三格式走 blob。</b>`downloadReport` 已设 `responseType: 'blob'`，这里只做浏览器内保存，
 * 不拼 `/report/{year}/download` 直链；拿到疑似错误响应（JSON/HTML）时拒绝保存，
 * 不把一个错误页存成 `.docx` 冒充导出成功。
 *
 * <p><b>归档清单的边界必须说清。</b>后端既没有归档动作端点（`archiveReport` 显式不可用），
 * 也没有「按年度列归档」端点。本页清单由逐年度查阅详情的结果构成，只代表本次会话查阅过的年度；
 * 不补造未查阅年度的行、不把空清单读成「服务端没有归档报告」。
 */
const FORMATS: { key: ReportFormat; label: string; ext: string }[] = [
  { key: 'docx', label: 'Word', ext: 'docx' },
  { key: 'pdf', label: 'PDF', ext: 'pdf' },
  { key: 'xlsx', label: 'Excel', ext: 'xlsx' },
]

interface StatusInfo {
  label: string
  tone: 'success' | 'warning' | 'danger' | 'info'
  hint: string
  exportable: boolean
}

/** 四态与后端 `ReportState.code()` 逐字对齐；未知状态不推断可导出（BI-12）。 */
const STATUS_TABLE: Record<string, StatusInfo> = {
  '生成中': {
    label: '生成中',
    tone: 'warning',
    hint: '尚无可用快照，下载保持禁用。后端按受理语义同步完成，可点「刷新详情」查看最新状态。',
    exportable: false,
  },
  '已生成': {
    label: '已生成',
    tone: 'success',
    hint: '快照已固化，三格式取自同一份数值（AC-38）；后续数据修正不改已生成报告（AC-37）。',
    exportable: true,
  },
  '数据不完整': {
    label: '数据不完整',
    tone: 'warning',
    hint: '存在不可计算指标，导出会带缺项标注；不得当作数据完整的报告使用，也不以 0 代填。',
    exportable: true,
  },
  '失败': {
    label: '失败',
    tone: 'danger',
    hint: '生成失败，没有可下载文件；可重新生成覆盖同一年度版本。',
    exportable: false,
  },
}

function statusOf(status: string): StatusInfo {
  return (
    STATUS_TABLE[status] ?? {
      label: status || '未提供状态',
      tone: 'info',
      hint: '未登记的状态码，不推断是否可导出；下载保持禁用，请刷新详情或联系管理员核对。',
      exportable: false,
    }
  )
}

interface ArchiveEntry {
  year: number
  title: string
  status: string
  version: number
  calculatorVersion: string
  archivedAt: string
}

const yearInput = ref(String(new Date().getFullYear()))
const yearValid = computed(() => /^\d{4}$/.test(yearInput.value.trim()))
const currentYear = computed(() => Number(yearInput.value.trim()))

const selectedFormats = reactive<Record<ReportFormat, boolean>>({ docx: true, pdf: true, xlsx: true })
const chosenFormats = computed(() => FORMATS.filter((f) => selectedFormats[f.key]).map((f) => f.key))

const generating = ref(false)
const generateError = ref('')
const generateResult = ref<ReportGenerateVO | null>(null)

const detail = useAsync<ReportDetailVO, number>((signal, params) =>
  getReportDetail(params as number, signal),
)
const state = detail.state
const archiveEntries = ref<ArchiveEntry[]>([])

/** 当前详情对应的年度；下载按它取，不用输入框（用户可能改了年度但还没查阅）。 */
const viewedYear = computed(() => state.value.data?.meta.reportYear ?? null)
const currentStatus = computed(() =>
  state.value.data ? statusOf(deriveReportStatus(state.value.data)) : null,
)

const metrics = computed(() =>
  Object.entries(state.value.data?.snapshot?.metrics ?? {}).map(([code, metric]) => ({
    code,
    value: metric.value,
    reason: metric.reason,
  })),
)
const paramValues = computed(() => Object.entries(state.value.data?.snapshot?.paramValues ?? {}))
const paramSummary = computed(() =>
  paramValues.value.map(([key, value]) => `${key}=${value}`).join('；'),
)

function refreshDetail(): void {
  if (viewedYear.value !== null) void loadDetail(viewedYear.value)
}

function formatUrl(format: ReportFormat): string {
  const meta = state.value.data?.meta
  if (!meta) return ''
  return ({ docx: meta.docxUrl, pdf: meta.pdfUrl, xlsx: meta.xlsxUrl })[format] ?? ''
}

function upsertArchive(year: number, data: ReportDetailVO): void {
  const entry: ArchiveEntry = {
    year,
    title: data.meta.title || '未提供标题',
    status: deriveReportStatus(data),
    version: data.meta.reportVersion,
    calculatorVersion: data.snapshot?.calculatorVersion || '未提供',
    archivedAt: data.meta.archivedAt || '',
  }
  const index = archiveEntries.value.findIndex((item) => item.year === year)
  const next = [...archiveEntries.value]
  if (index === -1) next.push(entry)
  else next[index] = entry
  archiveEntries.value = next.sort((a, b) => b.year - a.year)
}

async function loadDetail(year: number = currentYear.value): Promise<void> {
  if (!yearValid.value) return
  await detail.run(year)
  const data = state.value.data
  // 取消/旧请求会保留上一次 data：只有响应年度与本次查询一致才记入归档清单，
  // 否则会把旧年度的报告挂到新年度名下。
  if (data && !state.value.error && data.meta.reportYear === year) {
    upsertArchive(year, data)
  }
}

async function onGenerate(): Promise<void> {
  if (!yearValid.value || chosenFormats.value.length === 0 || generating.value) return
  generating.value = true
  generateError.value = ''
  generateResult.value = null
  try {
    const result = await generateReport({
      reportYear: currentYear.value,
      formats: chosenFormats.value,
    })
    generateResult.value = result
    // 受理成功即刷新该年度详情：下载入口与状态一律以详情为准
    await loadDetail(currentYear.value)
  } catch (err) {
    generateError.value = err instanceof Error ? err.message : '生成请求失败'
  } finally {
    generating.value = false
  }
}

/** 非信封响应不做业务码判断：错误 JSON 会原样成为 Blob，必须在这里挡住。 */
function assertReportBlob(blob: unknown): asserts blob is Blob {
  if (!(blob instanceof Blob)) throw new Error('下载响应不是文件流，未保存')
  if (blob.size === 0) throw new Error('下载内容为空，未保存文件')
  if (/json|html|text/i.test(blob.type)) {
    throw new Error(`服务端返回的不是报告文件（${blob.type || '未知类型'}，疑似错误响应），未保存`)
  }
}

function saveBlob(blob: Blob, filename: string): void {
  if (typeof URL.createObjectURL !== 'function') {
    throw new Error('当前环境不支持浏览器端保存文件')
  }
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}

const downloadState = reactive<Record<ReportFormat, { loading: boolean; error: string; hint: string }>>({
  docx: { loading: false, error: '', hint: '' },
  pdf: { loading: false, error: '', hint: '' },
  xlsx: { loading: false, error: '', hint: '' },
})

async function onDownload(format: ReportFormat): Promise<void> {
  const slot = downloadState[format]
  const year = viewedYear.value
  if (slot.loading || !currentStatus.value?.exportable || !formatUrl(format) || year === null) return
  slot.loading = true
  slot.error = ''
  slot.hint = ''
  try {
    const blob = await downloadReport(year, format)
    assertReportBlob(blob)
    const filename = `年度报告_${year}.${format}`
    saveBlob(blob, filename)
    slot.hint = `已保存 ${filename}（${blob.size} 字节）`
  } catch (err) {
    slot.error = err instanceof Error ? err.message : '下载失败'
  } finally {
    slot.loading = false
  }
}

function downloadDisabledReason(format: ReportFormat): string {
  if (!state.value.data) return '请先查阅该年度报告'
  if (!currentStatus.value?.exportable) return `当前状态「${currentStatus.value?.label}」不可下载`
  if (!formatUrl(format)) return '服务端未给出该格式的下载入口'
  return ''
}
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">年度报告</h2>
      <p class="subtitle">
        一年一份、三格式同源一份快照；状态与下载入口以报告详情为准，归档须可核对当时的口径版本。
      </p>
    </header>

    <!-- 生成 -->
    <section class="section">
      <h3 class="section-title">生成报告</h3>
      <div class="form-row">
        <label class="field">
          报告年度
          <input v-model="yearInput" class="control" type="text" inputmode="numeric" maxlength="4" />
        </label>
        <span class="check-group">
          <span class="check-label">输出格式（三格式同源于一份快照）</span>
          <label v-for="format in FORMATS" :key="format.key" class="check">
            <input v-model="selectedFormats[format.key]" type="checkbox" />
            {{ format.label }}（.{{ format.ext }}）
          </label>
        </span>
        <button
          type="button"
          class="btn btn--primary"
          :disabled="!yearValid || chosenFormats.length === 0 || generating"
          @click="onGenerate"
        >
          {{ generating ? '正在生成…' : '生成' }}
        </button>
      </div>
      <p v-if="!yearValid" class="state state--error">报告年度必须是 4 位数字，不预填数据范围。</p>
      <p v-else-if="chosenFormats.length === 0" class="state state--error">至少选择一种格式；未知格式服务端会按 40001 拒绝，不静默忽略。</p>

      <p v-if="generating" class="state">正在提交生成请求（受理语义，服务端同步固化快照）…</p>
      <p v-else-if="generateError" class="state state--error">
        生成失败：{{ generateError }}
        <button type="button" class="btn-link" @click="onGenerate">重试</button>
      </p>
      <div v-else-if="generateResult" class="result">
        <p class="result-line">
          受理号 <code>{{ generateResult.reportId }}</code> · 年度 {{ generateResult.reportYear }} ·
          版本 {{ generateResult.reportVersion }} · 受理状态
          <span class="badge" :class="'badge--' + statusOf(generateResult.status).tone">
            {{ statusOf(generateResult.status).label }}
          </span>
        </p>
        <p class="hint">已自动刷新该年度详情；下载按钮是否可用，以详情派生的状态为准。</p>
      </div>
      <p v-else class="state state--empty">
        尚未生成本年度报告。生成后显示受理号与受理状态；下载入口来自详情，不来自生成响应。
      </p>
    </section>

    <!-- 详情 -->
    <section class="section">
      <div class="section-head">
        <h3 class="section-title">报告详情 · 状态派生 · 三格式下载</h3>
        <div class="actions">
          <button type="button" class="btn" :disabled="!yearValid || state.loading" @click="loadDetail()">
            查阅详情
          </button>
          <button type="button" class="btn" :disabled="viewedYear === null || state.loading" @click="refreshDetail">
            刷新详情
          </button>
        </div>
      </div>
      <p class="hint">
        查阅年度取左侧输入框的 4 位数字；路径参数是年度而非行 id（D-17 / P-65）。没有独立状态端点，不轮询。
      </p>

      <p v-if="state.loading" class="state">正在读取 {{ yearInput }} 年度报告详情…</p>
      <p v-else-if="state.error" class="state state--error">
        详情加载失败：{{ state.error }}。该年度未记入归档清单，不补造条目。
        <button type="button" class="btn-link" @click="loadDetail()">重试</button>
      </p>
      <p v-else-if="!state.data" class="state state--empty">
        尚无详情。输入年度并点「查阅详情」，此处显示状态、口径版本、快照与下载入口。
      </p>

      <template v-else>
        <div class="detail">
          <p class="detail-title">
            {{ state.data?.meta.title || '未提供标题' }}
            <span class="badge" :class="'badge--' + (currentStatus?.tone ?? 'info')">{{ currentStatus?.label }}</span>
          </p>
          <p class="hint">{{ currentStatus?.hint }}</p>
          <div class="kv">
            <span>年度 <code>{{ state.data?.meta.reportYear }}</code></span>
            <span>报告版本 <code>{{ state.data?.meta.reportVersion }}</code></span>
            <span>报告编号 <code>{{ state.data?.meta.reportId || '未提供' }}</code></span>
            <span>归档时间 <code>{{ state.data?.meta.archivedAt || '无归档时间' }}</code></span>
          </div>
        </div>

        <div class="detail">
          <p class="detail-title">生成时的快照口径（AC-39 可追溯）</p>
          <div class="kv">
            <span>口径版本 <code>{{ state.data?.snapshot?.calculatorVersion || '未提供' }}</code></span>
            <span>数据起月 <code>{{ state.data?.snapshot?.dataStartMonth || '未提供' }}</code></span>
            <span>数据止月 <code>{{ state.data?.snapshot?.dataEndMonth || '未提供' }}</code></span>
          </div>
          <p v-if="paramValues.length" class="kv-line">参数快照：{{ paramSummary }}</p>
          <p v-else class="hint">快照未返回参数取值，不补造默认值。</p>
          <table v-if="metrics.length" class="mini-table">
            <thead>
              <tr><th scope="col">指标编码</th><th scope="col">数值 / 不可计算原因</th></tr>
            </thead>
            <tbody>
              <tr v-for="metric in metrics" :key="metric.code">
                <td>{{ metric.code }}</td>
                <td>
                  <span v-if="metric.reason" class="uncomputable">不可计算：{{ metric.reason }}</span>
                  <span v-else>{{ metric.value }}</span>
                </td>
              </tr>
            </tbody>
          </table>
          <p v-else class="hint">快照未返回指标明细，不以 0 或空清单冒充。</p>
        </div>

        <div class="downloads">
          <p class="detail-title">三格式下载（当前详情 {{ viewedYear }} 年度）</p>
          <div v-for="format in FORMATS" :key="format.key" class="download-row">
            <button
              type="button"
              class="btn btn--primary"
              :disabled="Boolean(downloadDisabledReason(format.key)) || downloadState[format.key].loading"
              :title="downloadDisabledReason(format.key)"
              @click="onDownload(format.key)"
            >
              {{ downloadState[format.key].loading ? '正在下载…' : `下载 ${format.label}（.${format.ext}）` }}
            </button>
            <span class="download-note">
              <template v-if="downloadDisabledReason(format.key)">
                已禁用：{{ downloadDisabledReason(format.key) }}
              </template>
              <template v-else>blob 流保存，不拼下载直链</template>
            </span>
            <span v-if="downloadState[format.key].hint" class="state state--ok">{{ downloadState[format.key].hint }}</span>
            <span v-if="downloadState[format.key].error" class="state state--error">
              {{ downloadState[format.key].error }}
              <button type="button" class="btn-link" @click="onDownload(format.key)">重试</button>
            </span>
          </div>
        </div>
      </template>
    </section>

    <!-- 归档清单 -->
    <section class="section">
      <h3 class="section-title">归档清单（标注当时的口径版本）</h3>
      <p class="hint">
        后端没有归档索引端点，本清单由本页逐年度「查阅详情」的结果构成，只代表本次会话查阅过的年度；
        不代表服务端归档全量，也不补造未查阅年度的行。归档时间来自 <code>meta.archivedAt</code>，是时间戳而非第五个状态。
      </p>

      <p v-if="state.loading" class="state">正在读取年度报告，清单暂不更新…</p>
      <table v-else-if="archiveEntries.length" class="archive-table">
        <thead>
          <tr>
            <th scope="col">年度</th>
            <th scope="col">标题</th>
            <th scope="col">状态</th>
            <th scope="col">报告版本</th>
            <th scope="col">口径版本（calculatorVersion）</th>
            <th scope="col">归档时间</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="entry in archiveEntries" :key="entry.year">
            <td>{{ entry.year }}</td>
            <td>{{ entry.title }}</td>
            <td><span class="badge" :class="'badge--' + statusOf(entry.status).tone">{{ statusOf(entry.status).label }}</span></td>
            <td>{{ entry.version }}</td>
            <td><code>{{ entry.calculatorVersion }}</code></td>
            <td>{{ entry.archivedAt || '无归档时间' }}</td>
          </tr>
        </tbody>
      </table>
      <p v-else class="state state--empty">
        尚未查阅任何年度报告。空清单只表示本次会话没有查阅记录，不代表服务端没有归档报告。
      </p>

      <div class="notice">
        <p class="notice-title">归档动作不可用</p>
        <p class="notice-text">{{ ARCHIVE_UNAVAILABLE }}</p>
        <p class="hint">
          REQ-32 的归档动作在领域已备，接口归后续阶段。本页不拼 <code>/report/{year}/archive</code> 直链、
          不调用 <code>archiveReport()</code>、不返回假成功；登记偏差见交付说明。
        </p>
        <button type="button" class="btn" disabled>归档当前年度（不可用）</button>
      </div>
    </section>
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
.hint {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.section {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
  margin-bottom: var(--ti-space-4);
}

.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.section-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.actions,
.form-row,
.check-group {
  display: flex;
  align-items: center;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.form-row {
  margin-top: var(--ti-space-3);
}

.field,
.check,
.check-label {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.field {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-2);
}

.control {
  font: inherit;
  font-size: var(--ti-font-sm);
  width: 96px;
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-elevated);
  color: var(--ti-color-text);
  padding: var(--ti-space-2) var(--ti-space-3);
}

.check {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-1);
}

.check-label {
  font-weight: 600;
}

.btn {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-primary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-3);
  cursor: pointer;
}

.btn--primary {
  background: var(--ti-color-primary);
  border-color: var(--ti-color-primary);
  color: var(--ti-color-text-inverse);
  font-weight: 600;
}

.btn:disabled {
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-hover);
  border-color: var(--ti-color-border);
  cursor: not-allowed;
}

.btn-link {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-primary);
  background: transparent;
  border: 0;
  padding: 0 var(--ti-space-1);
  text-decoration: underline;
  cursor: pointer;
}

.state {
  margin: var(--ti-space-3) 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.state--error {
  color: var(--ti-color-danger-text);
}

.state--empty {
  color: var(--ti-color-text-disabled);
}

.state--ok {
  color: var(--ti-color-success-text);
}

.result,
.detail,
.downloads {
  margin-top: var(--ti-space-3);
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-hover);
}

.result-line,
.detail-title {
  margin: 0;
  font-size: var(--ti-font-md);
  font-weight: 600;
}

.detail-title {
  margin-bottom: var(--ti-space-2);
}

.kv {
  display: flex;
  gap: var(--ti-space-4);
  flex-wrap: wrap;
  margin-top: var(--ti-space-2);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.kv-line {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.badge {
  display: inline-block;
  margin-left: var(--ti-space-2);
  padding: 1px var(--ti-space-2);
  border-radius: var(--ti-radius-sm);
  font-size: var(--ti-font-xs);
  font-weight: 600;
}

.badge--success { background: var(--ti-color-success-bg); color: var(--ti-color-success-text); }
.badge--warning { background: var(--ti-color-warning-bg); color: var(--ti-color-warning-text); }
.badge--danger { background: var(--ti-color-danger-bg); color: var(--ti-color-danger-text); }
.badge--info { background: var(--ti-color-info-bg); color: var(--ti-color-info-text); }

.mini-table,
.archive-table {
  width: 100%;
  border-collapse: collapse;
  margin-top: var(--ti-space-3);
  font-size: var(--ti-font-sm);
}

.mini-table th,
.mini-table td,
.archive-table th,
.archive-table td {
  padding: var(--ti-space-2) var(--ti-space-3);
  border-bottom: 1px solid var(--ti-color-border);
  text-align: left;
  color: var(--ti-color-text);
}

.mini-table th,
.archive-table th {
  background: var(--ti-color-bg-elevated);
  font-weight: 600;
  color: var(--ti-color-text-secondary);
}

.uncomputable {
  color: var(--ti-color-warning-text);
}

.download-row {
  display: flex;
  align-items: center;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
  margin-top: var(--ti-space-2);
}

.download-note {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.download-row .state {
  margin: 0;
}

.notice {
  margin-top: var(--ti-space-4);
  padding: var(--ti-space-3);
  border-left: 3px solid var(--ti-color-warning);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-warning-bg);
}

.notice-title {
  margin: 0 0 var(--ti-space-2);
  font-size: var(--ti-font-md);
  font-weight: 600;
  color: var(--ti-color-warning-text);
}

.notice-text {
  margin: 0;
  font-size: var(--ti-font-md);
  color: var(--ti-color-warning-text);
}

code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--ti-font-xs);
  background: var(--ti-color-bg-hover);
  padding: 1px 4px;
  border-radius: var(--ti-radius-sm);
}
</style>
