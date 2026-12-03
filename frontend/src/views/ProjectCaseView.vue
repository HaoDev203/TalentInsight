<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import {
  getCoverage,
  issueDownloadTicket,
  searchProjectCases,
  type CoverageQuery,
  type ProjectCaseQuery,
} from '@/api/resource'
import { useAsync } from '@/composables/useAsync'
import type { CoverageVO, ProjectCaseVO } from '@/types/api.generated'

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
 */
type TabKey = 'cases' | 'coverage'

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
    // 第 2 步：只使用服务端返回的 location 取文件，不在此拼接 token / 文件路径
    const link = document.createElement('a')
    link.href = ticket.location
    link.download = item.fileName || item.name
    document.body.appendChild(link)
    link.click()
    link.remove()
    downloadNotice[item.id] = `已签发短时令牌，到期 ${expiryText(ticket.expiresAtEpochSecond)}`
  } catch (err) {
    downloadError.value = err instanceof Error ? err.message : '下载失败'
  } finally {
    downloadingId.value = ''
  }
}

onMounted(() => {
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
          课程 id
          <input v-model="query.courseId" class="control" type="text" placeholder="留空 = 全部课程" />
        </label>
        <label v-if="tab === 'cases'" class="field">
          关键词
          <input v-model="query.keyword" class="control" type="text" placeholder="案例名称" />
        </label>
        <button v-if="tab === 'cases'" type="button" class="btn-primary" @click="loadCases()">检索案例</button>
        <button v-else type="button" class="btn-primary" @click="loadCoverage()">刷新覆盖率</button>
      </div>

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
                {{ item.resourceType || '未分类' }} · {{ item.fileName || '未提供文件名' }} ·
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
              <span class="metric-label">分子 · 已覆盖技能点</span>
              <strong class="metric-value">{{ coverage.covered }}</strong>
            </div>
            <div class="metric">
              <span class="metric-label">分母 · 全部已维护技能点</span>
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
                {{ kp.kpCode }} · {{ kp.kpName }}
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
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text);
  border-radius: var(--ti-radius-sm);
  border: 1px solid var(--ti-color-border-strong);
  background: var(--ti-color-bg-elevated);
  padding: var(--ti-space-2) var(--ti-space-3);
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
  padding: 0 var(--ti-space-1);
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
</style>
