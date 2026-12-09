<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import DataTable from '@/components/DataTable.vue'
import UncomputableHint from '@/components/UncomputableHint.vue'
import CleaningRulePanel from '@/components/CleaningRulePanel.vue'
import TraceDrawer from '@/components/TraceDrawer.vue'
import {
  getQualityScore,
  handleDqIssue,
  listDqIssues,
  SCORE_UNAVAILABLE,
} from '@/api/governance'
import type { DqIssueQueryParams } from '@/api/governance'
import type { PageResult } from '@/api/request'
import { useAsync } from '@/composables/useAsync'
import type { DqIssueVO } from '@/types/api.generated'

/**
 * 质量台账（tasks 6.6.2 / SCN-02 / AC-11、AC-12）。
 *
 * <p><b>评分卡显式登记 P-27</b>：`getQualityScore()` 会直接抛出「后端未提供质量评分端点
 * （P-27）」——plan 6.2 整条缺 `/governance/score`。这里调用它并把原因摆到卡片上，
 * 不渲染任何评分数值、不以零值占位，也不借 `batchMetrics` 另造一个「治理评分」。
 *
 * <p><b>下钻不丢筛选条件</b>：打开溯源、处理一条台账都只刷新当前 `query`，不重置
 * 状态 / 类型 / 分页。处理后记录仍在台账里，状态变化不影响「查看溯源」入口。
 *
 * <p>`serverSort` 下点表头只把排序参数回传服务端；「待处理优先」是对**当前页**的
 * 稳定展示排序，不改动服务端分页结果，两者不冲突。
 */
type IssueQuery = DqIssueQueryParams & { sortField?: string; sortOrder?: string }

const PENDING_STATUSES = new Set(['PENDING', 'UNHANDLED', 'OPEN', '待处理'])

const query = reactive({
  page: 1,
  size: 20,
  status: '',
  issueType: '',
})

const scoreNotice = ref(SCORE_UNAVAILABLE)

const issues = useAsync<PageResult<DqIssueVO>, DqIssueQueryParams>((signal, params) =>
  listDqIssues(params ?? {}, signal),
)
const state = issues.state
const isUncomputable = issues.isUncomputable

function currentQuery(extra?: { sortField?: string; sortOrder?: string }): IssueQuery {
  const params: IssueQuery = { page: query.page, size: query.size }
  if (query.status) params.status = query.status
  if (query.issueType) params.issueType = query.issueType
  if (extra?.sortField) {
    params.sortField = extra.sortField
    params.sortOrder = extra.sortOrder
  }
  return params
}

async function load(extra?: { sortField?: string; sortOrder?: string }): Promise<void> {
  await issues.run(currentQuery(extra))
  const data = issues.state.value.data
  if (data && !Array.isArray(data.list)) {
    issues.setReason('问题台账响应缺少 list 明细，无法展示台账')
  }
}

function isPending(status: string): boolean {
  return PENDING_STATUSES.has(status.toUpperCase()) || status === '待处理'
}

/** 当前页内待处理优先；稳定排序，不改变服务端分页顺序。 */
const sortedIssues = computed<DqIssueVO[]>(() =>
  [...(state.value.data?.list ?? [])].sort(
    (a, b) => Number(isPending(b.status)) - Number(isPending(a.status)),
  ),
)

const issueColumns = [
  { key: 'id', label: '记录编号' },
  { key: 'issueType', label: '问题类型', sortable: true },
  { key: 'fieldName', label: '字段' },
  { key: 'beforeValue', label: '处理前' },
  { key: 'afterValue', label: '处理后' },
  { key: 'status', label: '状态', sortable: true },
  { key: 'foundAt', label: '发现时间' },
  { key: 'handleRemark', label: '处理备注' },
]

const issueRows = computed<Record<string, unknown>[]>(() =>
  sortedIssues.value.map((issue) => ({
    id: issue.id,
    issueType: issue.issueType || '—',
    fieldName: issue.fieldName || '—',
    beforeValue: issue.beforeValue || '—',
    afterValue: issue.afterValue || '—',
    status: issue.status || '—',
    // foundAt 为空显示「未提供」，不显示 0、不留空白
    foundAt: issue.foundAt || '未提供',
    handleRemark: issue.handleRemark || '—',
  })),
)

const selectedId = ref('')
const selectedIssue = computed(
  () => sortedIssues.value.find((issue) => issue.id === selectedId.value) ?? null,
)

watch(
  () => state.value.data?.list,
  (list) => {
    if (!list || list.length === 0) {
      selectedId.value = ''
      return
    }
    if (!list.some((issue) => issue.id === selectedId.value)) {
      selectedId.value = list[0].id
    }
  },
  { immediate: true },
)

const traceOpen = ref(false)
const tracePostId = ref<string | null>(null)
const traceFoundAt = ref<string | null>(null)
const handleRemark = ref('')
const handleError = ref('')
const handling = ref(false)

function openTrace(): void {
  const issue = selectedIssue.value
  if (!issue) return
  // DqIssueVO 没有 postId 字段，此处以台账行 id 作为溯源标识（已登记的数据模型偏差）
  tracePostId.value = issue.id
  traceFoundAt.value = issue.foundAt || null
  traceOpen.value = true
}

async function handleSelected(): Promise<void> {
  const issue = selectedIssue.value
  if (!issue || handling.value) return
  handleError.value = ''
  handling.value = true
  try {
    await handleDqIssue(issue.id, { action: 'RESOLVED', remark: handleRemark.value })
    handleRemark.value = ''
    // 只用当前 query 刷新，不重置筛选条件；处理后记录仍在台账，仍可溯源
    await load()
  } catch (err) {
    handleError.value = err instanceof Error ? err.message : '处理失败'
  } finally {
    handling.value = false
  }
}

function onFilterChange(): void {
  query.page = 1
  void load()
}

function onPageChange(value: number): void {
  query.page = value
  void load()
}

function onSizeChange(value: number): void {
  query.size = value
  query.page = 1
  void load()
}

/** serverSort：只回传参数触发服务端取数，不在前端重排当前页。 */
function onSortChange(value: { key: string; order: string }): void {
  void load({ sortField: value.key, sortOrder: value.order })
}

onMounted(() => {
  // 端点不存在，函数直接抛错：显式登记，不吞掉、不发请求、不返回 0
  try {
    getQualityScore()
  } catch (err) {
    scoreNotice.value = err instanceof Error ? err.message : SCORE_UNAVAILABLE
  }
  void load()
})
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">质量台账</h2>
      <p class="subtitle">问题台账待处理优先；处理后仍可逐条溯源，筛选条件在下钻时保持不变。</p>
    </header>

    <!-- 评分卡：后端未提供端点，显式登记原因，不渲染任何评分数值 -->
    <section class="score-card" aria-label="质量评分卡">
      <h3 class="card-title">质量评分卡</h3>
      <p class="score-notice" role="status">{{ scoreNotice }}</p>
      <p class="score-reason">
        原因：plan 6.2 未定义 <code>/governance/score</code>，tasks 6.6.1 登记的 score
        无对应后端实现。本页不渲染任何评分数值，也不以零值占位；质量结论请以问题台账与逐条溯源为准。
      </p>
      <p class="score-ref">登记偏差：P-27，后端未提供质量评分端点</p>
    </section>

    <section class="ledger">
      <header class="ledger-head">
        <h3 class="card-title">问题台账</h3>
        <div class="filters">
          <label class="filter">
            状态
            <select v-model="query.status" class="control" @change="onFilterChange">
              <option value="">全部</option>
              <option value="PENDING">待处理</option>
              <option value="RESOLVED">已处理</option>
            </select>
          </label>
          <label class="filter">
            问题类型
            <input
              v-model="query.issueType"
              class="control"
              type="text"
              placeholder="按类型筛选"
              @change="onFilterChange"
            />
          </label>
        </div>
      </header>
      <p class="hint">
        当前页内待处理优先；表头排序走服务端（serverSort），只回传参数，不重排当前页。
      </p>

      <p v-if="state.error" class="error-note">
        台账加载失败：{{ state.error }}
        <button type="button" class="btn-link" @click="load()">重试</button>
      </p>
      <UncomputableHint v-else-if="isUncomputable()" :reason="state.reason" />
      <template v-else>
        <DataTable
          :columns="issueColumns"
          :rows="issueRows"
          :total="state.data?.total"
          :page="query.page"
          :size="query.size"
          :loading="state.loading"
          :server-sort="true"
          empty-text="无符合条件数据"
          @update:page="onPageChange"
          @update:size="onSizeChange"
          @sort-change="onSortChange"
        >
          <template #actions>
            <template v-if="issueRows.length > 0">
              <label class="action-label">
                记录
                <select v-model="selectedId" class="action-select">
                  <option
                    v-for="issue in sortedIssues"
                    :key="issue.id"
                    :value="issue.id"
                  >
                    {{ issue.id }}（{{ issue.status }}）
                  </option>
                </select>
              </label>
              <button type="button" class="btn-trace" :disabled="!selectedId" @click="openTrace">
                查看溯源
              </button>
              <input
                v-model="handleRemark"
                class="remark"
                type="text"
                placeholder="处理备注"
              />
              <button
                type="button"
                class="btn-handle"
                :disabled="!selectedId || handling"
                @click="handleSelected"
              >
                处理选中记录
              </button>
            </template>
          </template>
        </DataTable>
        <p v-if="handleError" class="error-note">{{ handleError }}</p>
        <p class="hint">
          DataTable 的 <code>#actions</code> 是工具栏插槽（通用组件未改），逐条「查看溯源」
          以该插槽内的记录选择提供；打开抽屉与处理记录都不会重置筛选条件。
        </p>
      </template>
    </section>

    <CleaningRulePanel class="cleaning" />

    <TraceDrawer
      v-model="traceOpen"
      :post-id="tracePostId"
      :found-at="traceFoundAt"
    />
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
.score-reason,
.score-ref {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.card-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.score-card,
.ledger {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
}

.score-card {
  margin-bottom: var(--ti-space-4);
  border-left: 3px solid var(--ti-color-warning);
}

.score-notice {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-warning-bg);
  color: var(--ti-color-warning-text);
  font-size: var(--ti-font-md);
  font-weight: 600;
}

.score-ref {
  color: var(--ti-color-text-disabled);
}

.ledger-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.filters,
.action-label,
.filter {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-2);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.control,
/* 输入控件保留自身尺寸；按钮的尺寸属性由 content-pages.css 三类规格统一接管 */
.action-select,
.remark {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text);
  border-radius: var(--ti-radius-sm);
  border: 1px solid var(--ti-color-border-strong);
  background: var(--ti-color-bg-elevated);
  padding: var(--ti-space-2) var(--ti-space-3);
}

.btn-trace,
.btn-handle,
.btn-link {
  font: inherit;
  color: var(--ti-color-text);
  border-radius: var(--ti-radius-sm);
  border: 1px solid var(--ti-color-border-strong);
  background: var(--ti-color-bg-elevated);
}

.action-select {
  min-width: 200px;
}

.remark {
  min-width: 140px;
}

.btn-trace,
.btn-handle {
  color: var(--ti-color-primary);
  cursor: pointer;
}

.btn-trace:disabled,
.btn-handle:disabled {
  color: var(--ti-color-text-disabled);
  border-color: var(--ti-color-border);
  cursor: not-allowed;
}

.btn-link {
  color: var(--ti-color-primary);
  background: transparent;
  border: 0;
  text-decoration: underline;
  cursor: pointer;
}

.control:focus-visible,
.action-select:focus-visible,
.remark:focus-visible,
.btn-trace:focus-visible,
.btn-handle:focus-visible,
.btn-link:focus-visible {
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

code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--ti-font-xs);
  background: var(--ti-color-bg-hover);
  padding: 1px 4px;
  border-radius: var(--ti-radius-sm);
}
</style>
