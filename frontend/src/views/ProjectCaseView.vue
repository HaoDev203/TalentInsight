<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import {
  fetchFileByTicket,
  getCoverage,
  issueDownloadTicket,
  listCourses,
  listKnowledgePoints,
  searchProjectCases,
  uploadProjectCase,
  type CoverageQuery,
  type ProjectCaseQuery,
} from '@/api/resource'
import { useAsync } from '@/composables/useAsync'
import { useUserStore } from '@/stores/user'
import type { CourseVO, CoverageVO, KnowledgePointVO, ProjectCaseVO } from '@/types/api.generated'

/**
 * 项目案例与覆盖率（tasks 6.9.3 / SCN-06 / REQ-24 / AC-30、AC-60、AC-61 / D-30、D-32）。
 *
 * <p><b>下载是两步、不是直链。</b>第一步 `issueDownloadTicket(id)` 只拿
 * `DownloadTicketVO { token, location, expiresAtEpochSecond }`——磁盘路径既不在
 * 案例列表里，也不在这个响应里；第二步才凭服务端签发的 `location`
 * （`/api/v1/files/{token}`）触发浏览器取文件。前端不拼 token、不拼文件直链，
 * 令牌是短时的，过期由服务端 40301 拒绝。
 *
 * <p><b>覆盖率是页内 Tab，不单开路由</b>（plan 6.3 第 3 条）：它与案例库共用
 * `courseId` 这一个筛选维度、数据源也是同一批案例。显示分子 / 分母 / 未关联标签数
 * 三项（D-32），并列未覆盖清单（AC-61）；分母或比率为不可计算时显示原因，
 * 不把 `rate=0` 读成「覆盖率 0%」（BI-12）。
 *
 * <p><b>上传表单的取舍</b>（v4.71 / P-88）：本页原本只能检索与下载——不是没做界面，
 * 是当时**后端只收元信息、没有任何上传端点**，前端即使画了表单也无处安放文件。
 * 现在走 `POST /project-cases/upload`（multipart），由服务端落盘并生成路径，
 * 界面既不需要、也拿不到磁盘路径。三点约定：
 * <ul>
 *   <li><b>写权限给专业负责人与系统管理员</b>（与后端闸门同口径：`WRITERS` 加上 D-37 的超管短路）。
 *       教师能看到页面但看不到按钮；这只是可见性，真正的拒绝在服务端。</li>
 *   <li><b>知识点至少 1 个</b>（DC-09）：前端在未选时禁用提交，不把必然失败的请求发出去。</li>
 *   <li><b>文件类型只做提示</b>：`accept` 是浏览器能力，可被绕过；白名单的权威判定在
 *       `LocalFileStorage`，这里重复一套正则只会让两边口径分叉。</li>
 * </ul>
 */
type TabKey = 'cases' | 'coverage'

const user = useUserStore()

const tab = ref<TabKey>('cases')
const query = reactive<ProjectCaseQuery & CoverageQuery>({ keyword: '', courseId: '' })

const casesAsync = useAsync<ProjectCaseVO[], ProjectCaseQuery>((signal, params) =>
  searchProjectCases(params ?? {}, signal),
)
const coverageAsync = useAsync<CoverageVO, CoverageQuery>((signal, params) =>
  getCoverage(params ?? {}, signal),
)
// 顶层 ref 才能在模板里自动解包
const casesState = casesAsync.state
const coverageState = coverageAsync.state

const downloadingId = ref('')
const downloadNotice = reactive<Record<string, string>>({})
const downloadError = ref('')

// ---- 上传案例（v4.71 / P-88）----
const RESOURCE_TYPES = ['案例文档', '数据集', '代码工程', '实验指导']
const ACCEPT_TYPES = '.pdf,.docx,.xlsx,.xls,.csv,.zip,.png,.jpg,.jpeg,.txt'

/**
 * 写入口可见性与后端闸门同口径：`WRITERS` 里的专业负责人，加上系统管理员。
 *
 * <p>系统管理员那一半来自 spec 4.4 第 4 条（D-37）：矩阵里该行写「—」是**职责分工口径**，
 * 实现口径另有明文——`SYS_ADMIN` 在角色闸门处被短路放行。`AuthContext.requireAnyRole`
 * 已按此实现（真机用 admin 令牌 `POST /project-cases/upload` 返回 200）。
 * 前端若只认 `MAJOR_LEADER`，就会做出「接口通、界面无入口」——超管面对一个自己明明
 * 有权限的页面，却找不到任何新增按钮。
 *
 * <p>教师仍然看不到（只读 + 下载）：让他点到一个必然 403 的按钮同样是缺陷。
 */
const canUpload = computed(() => user.hasRole('MAJOR_LEADER', 'SYS_ADMIN'))
const uploadOpen = ref(false)
const uploadForm = reactive({
  name: '',
  resourceType: RESOURCE_TYPES[0],
  industryScene: '',
  courseId: '',
})
const courses = ref<CourseVO[]>([])
const kpOptions = ref<KnowledgePointVO[]>([])
const selectedKpIds = ref<string[]>([])
const selectedFile = ref<File | null>(null)
const uploading = ref(false)
const uploadProgress = ref(0)
const uploadError = ref('')
const uploadNotice = ref('')

const canSubmitUpload = computed(
  () => uploadForm.name.trim() !== '' && selectedFile.value !== null && selectedKpIds.value.length > 0,
)

function toggleUpload(): void {
  uploadOpen.value = !uploadOpen.value
  if (!uploadOpen.value) return
  uploadError.value = ''
  uploadNotice.value = ''
  if (courses.value.length === 0) void loadCourses()
}

async function loadCourses(): Promise<void> {
  try {
    const page = await listCourses({ page: 1, size: 100 })
    courses.value = page.list ?? []
  } catch (err) {
    // 不静默成「没有课程」：空下拉会让人以为校内没有课程
    uploadError.value = err instanceof Error ? err.message : '课程列表加载失败'
  }
}

/** 换课程即清空已选知识点：跨课程混选会让「这个案例挂在哪门课」变得不可解释。 */
async function onCourseChange(): Promise<void> {
  selectedKpIds.value = []
  kpOptions.value = []
  if (!uploadForm.courseId) return
  try {
    kpOptions.value = await listKnowledgePoints(uploadForm.courseId)
  } catch (err) {
    uploadError.value = err instanceof Error ? err.message : '知识点加载失败'
  }
}

function onFileChange(event: Event): void {
  const input = event.target as HTMLInputElement
  selectedFile.value = input.files?.[0] ?? null
}

function toggleKp(id: string): void {
  const index = selectedKpIds.value.indexOf(id)
  if (index >= 0) selectedKpIds.value.splice(index, 1)
  else selectedKpIds.value.push(id)
}

async function submitUpload(): Promise<void> {
  if (!selectedFile.value || !canSubmitUpload.value || uploading.value) {
    uploadError.value = '名称、文件与至少 1 个关联知识点都是必填（DC-09）'
    return
  }
  uploadError.value = ''
  uploading.value = true
  uploadProgress.value = 0
  try {
    const form = new FormData()
    form.append('file', selectedFile.value)
    form.append('name', uploadForm.name.trim())
    form.append('resourceType', uploadForm.resourceType)
    if (uploadForm.industryScene.trim()) form.append('industryScene', uploadForm.industryScene.trim())
    // 逗号分隔，与后端 @RequestParam List<Long> 的绑定口径一致
    form.append('kpIds', selectedKpIds.value.join(','))
    const result = await uploadProjectCase(form, (event) => {
      if (event.total) uploadProgress.value = Math.round((event.loaded / event.total) * 100)
    })
    uploadNotice.value = `案例已创建（id ${result.caseId}），已刷新列表`
    uploadForm.name = ''
    uploadForm.industryScene = ''
    selectedFile.value = null
    selectedKpIds.value = []
    kpOptions.value = []
    uploadOpen.value = false
    await loadCases()
  } catch (err) {
    uploadError.value = err instanceof Error ? err.message : '上传失败'
  } finally {
    uploading.value = false
  }
}

const cases = computed<ProjectCaseVO[]>(() => casesState.value.data ?? [])
const coverage = computed<CoverageVO | null>(() => coverageState.value.data)

/** 生成的 rate 写的是 number，运行时不可计算时是 null + reason；按运行时事实判定。 */
const rateValue = computed<unknown>(() => coverage.value?.rate)
const rateUncomputable = computed(
  () =>
    Boolean(coverage.value?.reason) ||
    rateValue.value === null ||
    rateValue.value === undefined ||
    typeof rateValue.value !== 'number' ||
    Number.isNaN(rateValue.value),
)
const rateText = computed(() =>
  rateUncomputable.value ? '' : `${Number(Number(rateValue.value).toFixed(1))}%`,
)

function coverageParams(): CoverageQuery {
  return query.courseId ? { courseId: query.courseId } : {}
}

function caseParams(): ProjectCaseQuery {
  const params: ProjectCaseQuery = {}
  if (query.keyword) params.keyword = query.keyword
  if (query.courseId) params.courseId = query.courseId
  return params
}

async function loadCases(): Promise<void> {
  await casesAsync.run(caseParams())
}

async function loadCoverage(): Promise<void> {
  await coverageAsync.run(coverageParams())
}

function switchTab(next: TabKey): void {
  tab.value = next
  if (next === 'coverage') void loadCoverage()
}

function expiryText(epochSecond: string): string {
  const ms = Number(epochSecond) * 1000
  return Number.isFinite(ms) ? new Date(ms).toLocaleString() : '未提供'
}

async function downloadCase(item: ProjectCaseVO): Promise<void> {
  if (!item.downloadable || downloadingId.value) return
  downloadError.value = ''
  downloadingId.value = item.id
  try {
    // 第 1 步：签发短时令牌（响应不是 blob，也不含磁盘路径）
    const ticket = await issueDownloadTicket(item.id)
    // 第 2 步：凭 location 取字节。用请求实例而不是 <a href>——网关白名单只放行登录与
    // 健康检查，直接打开链接不带 Authorization 会 401（v4.71 / P-88 实测踩到）
    const blob = await fetchFileByTicket(ticket.location)
    const href = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = href
    link.download = item.fileName || item.name
    document.body.appendChild(link)
    link.click()
    link.remove()
    // 立即 revoke 会让部分浏览器在下载开始前就丢掉 blob，延后一拍
    setTimeout(() => URL.revokeObjectURL(href), 1000)
    downloadNotice[item.id] = `已下载，令牌到期 ${expiryText(ticket.expiresAtEpochSecond)}`
  } catch (err) {
    downloadError.value = err instanceof Error ? err.message : '下载失败'
  } finally {
    downloadingId.value = ''
  }
}

onMounted(() => {
  void loadCourses()
  void loadCases()
})
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">项目案例</h2>
      <p class="subtitle">
        案例与知识技能点多对多、可跨课程检索；下载走「签发短时令牌 → 凭令牌取文件」两步。
      </p>
    </header>

    <div class="tabs" role="tablist" aria-label="项目案例与覆盖率">
      <button
        type="button"
        class="tab"
        role="tab"
        :aria-selected="tab === 'cases'"
        @click="switchTab('cases')"
      >
        案例库
      </button>
      <button
        type="button"
        class="tab"
        role="tab"
        :aria-selected="tab === 'coverage'"
        @click="switchTab('coverage')"
      >
        覆盖率
      </button>
      <span class="tab-note">覆盖率是页内 Tab，不单开路由（plan 6.3 第 3 条）</span>
    </div>

    <section class="panel">
      <div class="filters">
        <label class="field">
          课程
          <select v-model="query.courseId" class="control" data-test="filter-course">
            <option value="">全部课程</option>
            <option v-for="course in courses" :key="course.id" :value="course.id">
              {{ course.name }}
            </option>
          </select>
        </label>
        <label v-if="tab === 'cases'" class="field">
          关键词
          <input v-model="query.keyword" class="control" type="text" placeholder="案例名称" />
        </label>
        <button v-if="tab === 'cases'" type="button" class="btn-primary" @click="loadCases()">检索案例</button>
        <button v-else type="button" class="btn-primary" @click="loadCoverage()">刷新覆盖率</button>
        <button
          v-if="tab === 'cases' && canUpload"
          type="button"
          class="btn-outline"
          data-test="toggle-upload"
          @click="toggleUpload()"
        >
          新建案例
        </button>
      </div>

      <!-- 新建案例弹窗：写权限只给专业负责人（与后端 WRITERS 一致），教师看不到按钮 -->
      <div v-if="tab === 'cases' && canUpload && uploadOpen" class="mask" @click.self="toggleUpload()">
        <div class="dialog" role="dialog" aria-modal="true" aria-label="新建项目案例">
          <header class="dialog-head">
            <h3 class="dialog-title">新建案例</h3>
            <button
              type="button"
              class="btn-close"
              aria-label="关闭新建案例弹窗"
              @click="toggleUpload()"
            >
              ×
            </button>
          </header>
          <div class="upload" data-test="upload-panel">
        <div class="upload-grid">
          <label class="field">
            案例名称 <span class="required">必填</span>
            <input v-model="uploadForm.name" class="control" type="text" data-test="upload-name" />
          </label>
          <label class="field">
            资源类型
            <select v-model="uploadForm.resourceType" class="control" data-test="upload-type">
              <option v-for="type in RESOURCE_TYPES" :key="type" :value="type">{{ type }}</option>
            </select>
          </label>
          <label class="field">
            所属课程
            <select
              v-model="uploadForm.courseId"
              class="control"
              data-test="upload-course"
              @change="onCourseChange()"
            >
              <option value="">请选择课程</option>
              <option v-for="course in courses" :key="course.id" :value="course.id">
                {{ course.name }}
              </option>
            </select>
          </label>
          <label class="field">
            行业场景（可选）
            <input v-model="uploadForm.industryScene" class="control" type="text" />
          </label>
          <label class="field field--wide">
            文件 <span class="required">必填</span>
            <input
              class="control"
              type="file"
              :accept="ACCEPT_TYPES"
              data-test="upload-file"
              @change="onFileChange"
            />
            <span v-if="selectedFile" class="hint">
              已选：{{ selectedFile.name }}（{{ Math.ceil(selectedFile.size / 1024) }} KB）
            </span>
          </label>
        </div>

        <div v-if="uploadForm.courseId" class="kp-picker">
          <p class="hint">关联知识点（至少 1 个，DC-09）：</p>
          <p v-if="kpOptions.length === 0" class="hint">该课程下暂无知识点，请先维护技能点。</p>
          <label v-for="kp in kpOptions" :key="kp.id" class="kp-item">
            <input
              type="checkbox"
              :checked="selectedKpIds.includes(kp.id)"
              @change="toggleKp(kp.id)"
            />
            {{ kp.code }} {{ kp.name }}
          </label>
        </div>

        <div class="upload-actions">
          <p v-if="uploading" class="hint">上传中 {{ uploadProgress }}%</p>
          <p v-else-if="!canSubmitUpload" class="hint">名称、文件与至少 1 个知识点未填齐</p>
          <button type="button" class="btn-outline" @click="toggleUpload()">取消</button>
          <button
            type="button"
            class="btn-primary"
            :disabled="!canSubmitUpload || uploading"
            data-test="upload-submit"
            @click="submitUpload()"
          >
            {{ uploading ? '上传中…' : '上传并创建案例' }}
          </button>
        </div>
        <p v-if="uploadError" class="error-note">{{ uploadError }}</p>
        </div>
      </div>
    </div>
      <p v-if="tab === 'cases' && uploadNotice" class="notice">{{ uploadNotice }}</p>

      <template v-if="tab === 'cases'">
        <p v-if="casesState.error" class="error-note">
          {{ casesState.error }}
          <button type="button" class="btn-link" @click="loadCases()">重试</button>
        </p>
        <p v-else-if="casesState.loading" class="state-note">正在加载…</p>
        <p v-else-if="cases.length === 0" class="state-note">无符合条件数据</p>
        <ul v-else class="rows">
          <li v-for="item in cases" :key="item.id" class="row" :data-id="item.id">
            <div class="row-head">
              <span class="case-name">{{ item.name }}</span>
              <span class="meta">
                {{ item.resourceType || '未分类' }}，{{ item.fileName || '未提供文件名' }}，
                {{ item.sizeBytes }} bytes
              </span>
            </div>
            <p class="hint">
              行业场景：{{ item.industryScene || '未提供' }}；关联技能点：
              {{ item.knowledgePointIds.length > 0 ? item.knowledgePointIds.join('、') : '无' }}
            </p>
            <div class="row-actions">
              <button
                type="button"
                class="btn-outline"
                :disabled="!item.downloadable || downloadingId === item.id"
                @click="downloadCase(item)"
              >
                下载（两步令牌）
              </button>
              <span v-if="!item.downloadable" class="hint">无可下载文件，服务端返回 40901</span>
              <span v-else-if="downloadNotice[item.id]" class="notice">{{ downloadNotice[item.id] }}</span>
            </div>
          </li>
        </ul>
        <p v-if="downloadError" class="error-note">{{ downloadError }}</p>
      </template>

      <template v-else>
        <p v-if="coverageState.error" class="error-note">
          {{ coverageState.error }}
          <button type="button" class="btn-link" @click="loadCoverage()">重试</button>
        </p>
        <p v-else-if="coverageState.loading" class="state-note">正在加载…</p>
        <template v-else-if="coverage">
          <div class="metrics">
            <div class="metric">
              <span class="metric-label">已覆盖技能点（分子）</span>
              <strong class="metric-value">{{ coverage.covered }}</strong>
            </div>
            <div class="metric">
              <span class="metric-label">全部已维护技能点（分母）</span>
              <strong class="metric-value">{{ coverage.total }}</strong>
            </div>
            <div class="metric">
              <span class="metric-label">未关联标签数（不进分母）</span>
              <strong class="metric-value">{{ coverage.unlinkedCount }}</strong>
            </div>
          </div>

          <!-- 不可计算显示原因，不把 rate=0 读成 0% -->
          <div v-if="rateUncomputable" class="uncomputable" role="status">
            <span class="mark" aria-hidden="true">!</span>
            <span>覆盖率不可计算：{{ coverage.reason || '分母为零或口径未就绪' }}</span>
          </div>
          <p v-else class="rate">资源覆盖率 <strong>{{ rateText }}</strong></p>

          <div class="uncovered">
            <h3 class="sub-title">未覆盖技能点（{{ coverage.uncovered.length }}）</h3>
            <p v-if="coverage.uncovered.length === 0" class="hint">未覆盖清单为空。</p>
            <ul v-else>
              <li v-for="kp in coverage.uncovered" :key="kp.kpCode">
                {{ kp.kpCode }} {{ kp.kpName }}
              </li>
            </ul>
          </div>
        </template>
        <p v-else class="state-note">请选择筛选条件并刷新覆盖率</p>
      </template>
    </section>
  </section>
</template>

<style scoped>
.page {
  max-width: var(--ti-content-max-width);
}

.head,
.tabs,
.panel {
  margin-bottom: var(--ti-space-4);
}

.title {
  margin: 0;
  font-size: var(--ti-font-xl);
}

.subtitle,
.hint,
.state-note,
.meta,
.tab-note,
.metric-label {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.sub-title {
  margin: 0;
  font-size: var(--ti-font-md);
}

.tabs {
  display: flex;
  align-items: center;
  gap: var(--ti-space-3);
  border-bottom: 1px solid var(--ti-color-border);
}

.tab {
  font: inherit;
  font-size: var(--ti-font-md);
  color: var(--ti-color-text-secondary);
  background: transparent;
  border: 0;
  border-bottom: 2px solid transparent;
  padding: var(--ti-space-2) var(--ti-space-3);
  cursor: pointer;
}

.tab[aria-selected='true'] {
  color: var(--ti-color-primary);
  border-bottom-color: var(--ti-color-primary);
  font-weight: 600;
}

.tab-note {
  margin: 0 0 0 auto;
}

.panel {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
}

.filters {
  display: flex;
  align-items: flex-end;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
  margin-bottom: var(--ti-space-4);
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--ti-space-1);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.control,
.btn-outline,
.btn-primary,
.btn-link {
  font: inherit;
  color: var(--ti-color-text);
  border-radius: var(--ti-radius-sm);
  border: 1px solid var(--ti-color-border-strong);
  background: var(--ti-color-bg-elevated);
}

.btn-primary {
  color: var(--ti-color-text-inverse);
  background: var(--ti-color-primary);
  border-color: var(--ti-color-primary);
  cursor: pointer;
}

.btn-outline {
  cursor: pointer;
}

.btn-outline:disabled {
  color: var(--ti-color-text-disabled);
  border-color: var(--ti-color-border);
  cursor: not-allowed;
}

.btn-link {
  color: var(--ti-color-primary);
  border: 0;
  background: transparent;
  text-decoration: underline;
  cursor: pointer;
}

.rows {
  list-style: none;
  margin: 0;
  padding: 0;
}

.row {
  border-top: 1px solid var(--ti-color-border);
  padding: var(--ti-space-3) 0;
}

.row-head {
  display: flex;
  align-items: baseline;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.case-name {
  font-size: var(--ti-font-md);
  font-weight: 600;
}

.meta {
  margin: 0;
}

.row-actions {
  display: flex;
  align-items: center;
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-2);
  flex-wrap: wrap;
}

.notice {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-success-text);
}

.upload {
  margin-top: var(--ti-space-3);
  min-width: 0;
}

.upload-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-3);
}

.field--wide {
  grid-column: 1 / -1;
}

.required {
  color: var(--ti-color-danger-text);
}

.kp-picker {
  display: flex;
  flex-wrap: wrap;
  gap: var(--ti-space-2) var(--ti-space-4);
  align-items: center;
  margin-top: var(--ti-space-3);
}

.kp-item {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-1);
  font-size: var(--ti-font-sm);
}

.upload-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-3);
}

.upload-actions .hint {
  margin: 0 auto 0 0;
  color: var(--ti-color-warning-text);
}

.metrics {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: var(--ti-space-3);
  margin-bottom: var(--ti-space-4);
}

.metric {
  display: flex;
  flex-direction: column;
  gap: var(--ti-space-2);
  padding: var(--ti-space-3);
  background: var(--ti-color-bg-hover);
  border-radius: var(--ti-radius-sm);
}

.metric-label {
  margin: 0;
}

.metric-value {
  font-size: var(--ti-font-2xl);
  font-variant-numeric: tabular-nums;
}

.rate {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.uncomputable {
  display: flex;
  align-items: flex-start;
  gap: var(--ti-space-3);
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-info-bg);
  color: var(--ti-color-info-text);
  font-size: var(--ti-font-sm);
}

.mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 20px;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: var(--ti-color-bg-elevated);
  font-weight: 700;
}

.uncovered {
  margin-top: var(--ti-space-4);
}

.uncovered ul {
  margin: var(--ti-space-2) 0 0;
  padding-left: var(--ti-space-5);
  font-size: var(--ti-font-md);
}

.error-note {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-2) var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-danger-bg);
  color: var(--ti-color-danger-text);
  font-size: var(--ti-font-sm);
}

/* ---- 新建案例弹窗：与全站弹层同源（mask + 面板 + 头/体/脚） ---- */
.mask {
  position: fixed;
  inset: 0;
  z-index: 20;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--ti-space-4);
  background: rgba(9, 30, 66, 0.55);
}

.dialog {
  width: 100%;
  max-width: 720px;
  max-height: 90vh;
  overflow-y: auto;
  background: var(--ti-color-bg-elevated);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-lg);
  padding: var(--ti-space-5);
}

.dialog-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ti-space-3);
}

.dialog-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.btn-close {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  flex: 0 0 24px;
  border: 0;
  border-radius: var(--ti-radius-sm);
  background: transparent;
  color: var(--ti-color-text-disabled);
  font-size: 16px;
  line-height: 1;
  cursor: pointer;
}

.btn-close:hover {
  color: var(--ti-color-text);
  background: var(--ti-color-bg-hover);
}

@media (max-width: 640px) {
  .mask {
    padding: var(--ti-space-2);
  }

  .dialog {
    max-width: 100%;
  }
}
</style>
