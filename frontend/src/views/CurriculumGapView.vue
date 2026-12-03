<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { GapParams } from '@/api/gap'
import { GAP_STATUS_LABEL, useGapStore } from '@/stores/gap'
import { useUserStore } from '@/stores/user'
import type { GapDirectionVO } from '@/types/api.generated'

/**
 * 课程缺口分析（tasks 6.9.7 / SCN-07 / REQ-27 / AC-33、AC-34、AC-35）。
 *
 * <p><b>三态是业务结论，不是请求失败</b>：后端三态都走 HTTP 200 + `status`
 * （正常 / 依据不足 / 分析不可用），`stores/gap.ts` 把它们折成
 * `conclusion`，与「这一次请求」的 idle/loading/error 互不替代。
 * 「依据不足」与「分析不可用」都渲染 `reason` 原文，不输出缺口卡片，
 * 也不写「无缺口」「暂无数据」这类把空清单当结论的文案（BI-09、BI-12）。
 *
 * <p><b>取消不落地</b>：点「取消」只调 `store.cancel()`；被取消 / 被新请求取代的
 * 响应不会写进 `result` / `conclusion` / `conclusions`（store 已按 AbortSignal
 * 判定）。结论只在内存里按筛选条件记忆，不写 localStorage。
 *
 * <p><b>教师隐藏可唯一定位校外企业的字段（spec 4.3 / BI-08、tasks 6.9.7）。</b>
 * 后端 `GapDirectionVO` 结构上只有 `postCount` / `enterpriseCount` 两个聚合计数，
 * 没有企业名、企业标识、原文链接；本页在下钻明细里仍按角色过滤这些键，
 * 并保证教师视图只看到聚合计数。<b>这是界面可见性控制，不是安全边界</b>：
 * 真正的裁决在网关鉴权与服务端数据范围校验（plan 7.1）。
 *
 * <p><b>缺口结论不进入单据流程</b>：页内没有「确认 / 审批」类按钮，只有
 * 「去提交课程更新建议」跳转，且带上缺口标题供建议页预填内容。
 * 路由在 `/resource/` 而接口在 `/analysis/curriculum-gap`，前缀不同是刻意的
 * （plan 6.3 第 6 条），不要跟接口前缀拼路由。
 *
 * <p>登记偏差：`curriculum-gap` 是单端点，未下发逐条岗位明细；点标签下钻只复用
 * 本次结论里的聚合依据，不构造原文直链、不假装能打开逐条帖子。
 */
const router = useRouter()
const route = useRoute()
const gap = useGapStore()
const user = useUserStore()

const filters = reactive({ region: '', from: '', to: '', topN: 50 })
const activeGapIndex = ref<number | null>(null)
const activeTagId = ref('')

// store 的 refs 通过 computed 收敛，模板里只消费解包后的值
const viewState = computed(() => gap.viewState)
const conclusion = computed(() => gap.conclusion)
const result = computed(() => gap.result)
const storeError = computed(() => gap.error)
const basis = computed(() => result.value?.basis ?? null)
const gaps = computed<GapDirectionVO[]>(() => result.value?.gaps ?? [])
const isTeacher = computed(() => user.hasRole('TEACHER'))

/** 等待态：提交中或轮询中。 */
const isWaiting = computed(
  () => viewState.value === 'submitting' || viewState.value === 'polling',
)
/** 进度百分比；总量未知（total=0）时进度条走不确定态，而不是画一条 0% 的实心条。 */
const progressPercent = computed(() => Math.round((gap.task?.progress ?? 0) * 100))
const hasKnownTotal = computed(() => (gap.task?.total ?? 0) > 0)
const waitingTitle = computed(() =>
  viewState.value === 'submitting' ? '正在提交分析任务…' : '模型正在后台分析…',
)

/** 可唯一定位到某校外企业或某条校外发布帖的字段（spec 4.3 判定口径）。 */
const EXTERNAL_IDENTITY_KEYS = new Set([
  'enterpriseName',
  'enterpriseId',
  'companyName',
  'originUrl',
  'postUrl',
  'postId',
])

const DETAIL_LABELS: Record<string, string> = {
  title: '缺口名称',
  postCount: '支撑岗位数',
  enterpriseCount: '支撑企业数',
  reason: '支撑数原因',
  status: '结论状态',
}

/** 下钻明细：当前缺口方向的非数组字段；上游若扩展出可唯一定位字段，由 visibleDetail 按角色过滤。 */
const detailEntries = computed<[string, unknown][]>(() => {
  const index = activeGapIndex.value
  if (index === null || !gaps.value[index]) return []
  const raw = gaps.value[index] as unknown as Record<string, unknown>
  return Object.entries(raw).filter(([, value]) => !Array.isArray(value))
})

function visibleDetail(entries: [string, unknown][]): [string, unknown][] {
  return isTeacher.value ? entries.filter(([key]) => !EXTERNAL_IDENTITY_KEYS.has(key)) : entries
}

function detailLabel(key: string): string {
  return DETAIL_LABELS[key] ?? key
}

function currentParams(): GapParams {
  const params: GapParams = { topN: filters.topN }
  if (filters.region) params.region = filters.region
  if (filters.from) params.from = filters.from
  if (filters.to) params.to = filters.to
  return params
}

async function analyze(): Promise<void> {
  activeGapIndex.value = null
  activeTagId.value = ''
  await gap.analyze(currentParams())
}

/** 重试沿用上一次生效的筛选，不悄悄换成当前草稿。 */
async function retry(): Promise<void> {
  await gap.analyze(gap.lastParams ?? currentParams())
}

/** 取消只停本次请求：结论不落地，也不算错误（stores/gap.ts 的 cancel 契约）。 */
function onCancel(): void {
  gap.cancel()
}

/** 生成类型写的是 string，运行时不可计算时后端下发 null + reason；按运行时事实判定。 */
function countText(value: unknown, reason: string): string {
  if (value === null || value === undefined || value === '') {
    return reason ? `不可计算（${reason}）` : '不可计算'
  }
  return String(value)
}

function courseText(courses: string[]): string {
  return courses.length > 0 ? courses.join('、') : '没有部分覆盖的课程'
}

function openDrill(index: number, tagId: string): void {
  activeGapIndex.value = index
  activeTagId.value = tagId
}

function goSuggestion(direction: GapDirectionVO): void {
  void router.push({
    path: '/resource/course-suggestions',
    query: { title: direction.title },
  })
}

/**
 * 任务号进 URL：刷新或从别的页面回来时按 `?task=` 续看，而不是重新提交。
 *
 * <p>用 `replace` 不用 `push`：每 2 秒一次轮询若都进历史，返回键会变成「退回上一个进度」。
 * 只改 query，不改 path——路径表达「这是哪一页」，query 表达「这一页在看哪个任务」。
 */
watch(
  () => gap.taskId,
  (id) => {
    const query = { ...route.query }
    if (id) {
      query.task = id
    } else {
      delete query.task
    }
    void router.replace({ path: route.path, query })
  },
)

onMounted(() => {
  const preset = route.query.task
  if (typeof preset === 'string' && preset) {
    // 已经有一个在跑（或刚跑完）的任务：接着看，不重新提交——
    // 重提等于让用户再等一遍，还白烧一次模型调用。
    gap.resume(preset)
    return
  }
  void gap.analyze(currentParams())
})

onBeforeUnmount(() => {
  // 离开页面停止轮询；任务号已进 URL，回来能接着看
  gap.stop()
})
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">课程缺口分析</h2>
      <p class="subtitle">
        筛选（区域 / 时间 / Top N）→ 缺口方向卡片 → 点依据标签下钻。结论是可反复重算的派生结果，
        页内只给「去提交课程更新建议」的跳转。
      </p>
    </header>

    <section class="panel filters" aria-label="缺口筛选">
      <label class="field">
        区域
        <input v-model="filters.region" class="control" type="text" placeholder="留空 = 服务端默认口径" />
      </label>
      <label class="field">
        起始月份
        <input v-model="filters.from" class="control" type="text" placeholder="YYYY-MM" />
      </label>
      <label class="field">
        结束月份
        <input v-model="filters.to" class="control" type="text" placeholder="YYYY-MM" />
      </label>
      <label class="field">
        Top N
        <input v-model.number="filters.topN" class="control" type="number" min="1" />
      </label>
      <button type="button" class="btn-primary" @click="analyze">分析</button>
      <p class="hint">
        时间窗留空由服务端按默认口径取数，不预填「全部时间」；结论只在内存里按筛选条件记忆，不写 localStorage。
      </p>
    </section>

    <!-- 等待态：模型在后台跑，页面给进度与已用时长，而不是一个干转的圈 -->
    <section v-if="isWaiting" class="waiting" role="status" data-state="waiting">
      <div class="waiting-head">
        <strong class="waiting-title">{{ waitingTitle }}</strong>
        <span class="waiting-elapsed">已用 {{ gap.elapsedSeconds }} 秒</span>
      </div>
      <div
        class="progress"
        :class="{ 'progress--indeterminate': !hasKnownTotal }"
        role="progressbar"
        :aria-valuenow="hasKnownTotal ? progressPercent : undefined"
        aria-valuemin="0"
        aria-valuemax="100"
        data-progress
      >
        <div class="progress-bar" :style="{ width: `${hasKnownTotal ? progressPercent : 100}%` }"></div>
      </div>
      <p class="hint">
        单次通常 30–60 秒。可以离开本页，回来会接着看同一个任务；刷新也不会重新发起。
      </p>
      <button type="button" class="btn-cancel" @click="onCancel">取消本次分析</button>
    </section>

    <!-- 任务失效：不是「没有缺口」，而是「这一次的结果已经拿不到了」 -->
    <section
      v-else-if="viewState === 'expired'"
      class="state-card state-card--expired"
      role="status"
      data-state="expired"
    >
      <h3 class="card-title">任务已失效</h3>
      <p class="reason-text" data-reason>{{ storeError }}</p>
      <p class="hint">
        服务重启或任务超过保留时长（10 分钟）会丢失任务。这只说明这一次的结果取不回来了，
        <strong>不代表本校没有缺口</strong>；重新发起即可。
      </p>
      <button type="button" class="btn-retry" @click="retry">重新发起</button>
    </section>

    <p v-else-if="viewState === 'error'" class="error-note">
      缺口分析失败：{{ storeError }}
      <button type="button" class="btn-retry" @click="retry">重试</button>
    </p>

    <!-- 正常态：依据标签与支撑岗位数逐卡可见 -->
    <template v-else-if="conclusion === 'normal'">
      <section class="summary" aria-label="结论依据">
        <h3 class="card-title">结论状态：{{ GAP_STATUS_LABEL.normal }}</h3>
        <p class="hint" data-basis-summary>
          需求侧依据标签：热度 {{ basis?.hotTagCount ?? 0 }} + 紧缺 {{ basis?.shortageTagCount ?? 0 }}；
          供给侧已覆盖标签 {{ basis?.coveredTagCount ?? 0 }}。
        </p>
        <button type="button" class="btn-outline" @click="retry">重新分析</button>
      </section>

      <div class="cards">
        <article v-for="(direction, index) in gaps" :key="direction.title" class="gap-card" :data-title="direction.title">
          <header class="card-head">
            <h3 class="gap-title">{{ direction.title }}</h3>
          </header>
          <div class="gap-metrics">
            <div class="metric" data-basis-tags>
              <span class="metric-label">依据标签</span>
              <strong class="metric-value">{{ direction.tagIds.length }} 个</strong>
            </div>
            <div class="metric" data-post-count>
              <span class="metric-label">支撑岗位数</span>
              <strong class="metric-value">{{ countText(direction.postCount, direction.reason) }}</strong>
            </div>
            <div class="metric">
              <span class="metric-label">支撑企业数</span>
              <strong class="metric-value">{{ countText(direction.enterpriseCount, direction.reason) }}</strong>
            </div>
          </div>
          <p v-if="direction.reason" class="reason-note">支撑数原因：{{ direction.reason }}</p>

          <p class="tags-label">依据技能标签（点标签下钻）</p>
          <div class="tags">
            <button
              v-for="tagId in direction.tagIds"
              :key="tagId"
              type="button"
              class="tag-drill"
              @click="openDrill(index, tagId)"
            >
              {{ tagId }}
            </button>
          </div>

          <p class="courses">部分覆盖的课程：{{ courseText(direction.partiallyCoveredCourses) }}</p>
          <button type="button" class="btn-suggest" @click="goSuggestion(direction)">
            去提交课程更新建议
          </button>
        </article>
      </div>

      <section v-if="activeTagId" class="drill" aria-label="标签下钻明细">
        <h3 class="card-title">下钻：标签 {{ activeTagId }}</h3>
        <ul class="detail">
          <li v-for="[key, value] in visibleDetail(detailEntries)" :key="key">
            <span class="detail-key">{{ detailLabel(key) }}</span>
            <span class="detail-value">{{ value }}</span>
          </li>
        </ul>
        <p class="boundary">
          教师视图：缺口卡只展示聚合计数（岗位数 / 企业数 / 标签数），不展示企业名称、企业标识、
          原文链接 / 帖子链接等可唯一定位校外企业或发布帖的字段。此为界面可见性控制，
          <strong>不是安全边界</strong>；真正的裁决在网关鉴权与服务端数据范围校验（plan 7.1 / BI-08）。
        </p>
        <p class="hint">
          登记偏差：<code>curriculum-gap</code> 是单端点，未下发逐条岗位明细；下钻只复用本次结论的
          聚合依据，不构造原文直链。
        </p>
      </section>
    </template>

    <!-- 依据不足：原因原文 + 三侧计数，不渲染卡片、不写「无缺口」 -->
    <section
      v-else-if="conclusion === 'insufficient'"
      class="state-card state-card--insufficient"
      role="status"
      data-state="insufficient"
    >
      <h3 class="card-title">{{ GAP_STATUS_LABEL.insufficient }}</h3>
      <p class="reason-text" data-reason>{{ result?.reason }}</p>
      <p class="hint">
        本次未输出缺口清单，不能据此得出本校不缺课的结论。请补齐课程技能标签基线（OI-13）
        或放宽筛选范围后再分析。
      </p>
      <p class="hint" data-basis-summary>
        三侧计数：热度标签 {{ basis?.hotTagCount ?? 0 }} / 紧缺标签 {{ basis?.shortageTagCount ?? 0 }} /
        已覆盖标签 {{ basis?.coveredTagCount ?? 0 }}。
      </p>
      <button type="button" class="btn-retry" @click="retry">重试</button>
    </section>

    <!-- 分析不可用：原因原文 + 重试，不回退为空清单 -->
    <section
      v-else-if="conclusion === 'unavailable'"
      class="state-card state-card--unavailable"
      role="status"
      data-state="unavailable"
    >
      <h3 class="card-title">{{ GAP_STATUS_LABEL.unavailable }}</h3>
      <p class="reason-text" data-reason>{{ result?.reason }}</p>
      <p class="hint">
        本次未得出结论；热度与紧缺结果仍可正常查看，既有课程更新建议不受影响（BI-09）。
      </p>
      <button type="button" class="btn-retry" @click="retry">重试</button>
    </section>

    <p v-else class="state-note">请设置筛选条件并发起分析</p>
  </section>
</template>

<style scoped>
.page {
  max-width: var(--ti-content-max-width);
}

.head,
.filters,
.summary,
.cards,
.drill,
.state-card {
  margin-bottom: var(--ti-space-4);
}

.title {
  margin: 0;
  font-size: var(--ti-font-xl);
}

.subtitle,
.hint,
.state-note,
.courses,
.tags-label {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.card-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.panel,
.summary,
.gap-card,
.drill,
.state-card {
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
}

.filters .hint {
  flex: 1 1 100%;
  margin: 0;
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--ti-space-1);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.control,
.btn-primary,
.btn-outline,
.btn-retry,
.btn-cancel,
.btn-suggest,
.tag-drill {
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

.btn-outline,
.btn-retry,
.btn-cancel,
.btn-suggest,
.tag-drill {
  cursor: pointer;
}

.btn-suggest {
  color: var(--ti-color-primary);
}

.btn-cancel {
  color: var(--ti-color-danger-text);
  margin-left: var(--ti-space-2);
}

.btn-retry {
  color: var(--ti-color-primary);
  margin-top: var(--ti-space-3);
}

.summary {
  display: flex;
  align-items: baseline;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.summary .hint {
  margin: 0;
  flex: 1 1 320px;
}

.cards {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(300px, 1fr));
  gap: var(--ti-space-4);
}

.card-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
}

.gap-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.gap-metrics {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--ti-space-2);
  margin-top: var(--ti-space-3);
}

.metric {
  display: flex;
  flex-direction: column;
  gap: var(--ti-space-1);
  padding: var(--ti-space-2);
  background: var(--ti-color-bg-hover);
  border-radius: var(--ti-radius-sm);
}

.metric-label {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.metric-value {
  font-size: var(--ti-font-md);
  font-variant-numeric: tabular-nums;
}

.reason-note {
  margin: var(--ti-space-2) 0 0;
  padding: var(--ti-space-2);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-info-bg);
  color: var(--ti-color-info-text);
  font-size: var(--ti-font-sm);
}

.tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--ti-space-2);
  margin-top: var(--ti-space-2);
}

.tag-drill {
  color: var(--ti-color-primary);
  padding: var(--ti-space-1) var(--ti-space-2);
}

.btn-suggest {
  margin-top: var(--ti-space-4);
}

.detail {
  list-style: none;
  margin: var(--ti-space-3) 0 0;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: var(--ti-space-2) var(--ti-space-4);
}

.detail li {
  display: flex;
  gap: var(--ti-space-2);
  font-size: var(--ti-font-sm);
}

.detail-key {
  color: var(--ti-color-text-secondary);
  min-width: 96px;
}

.detail-value {
  font-weight: 600;
}

.boundary {
  margin: var(--ti-space-4) 0 0;
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-info-bg);
  color: var(--ti-color-info-text);
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
}

/* 等待态：进度 + 已用时长，明确「可以离开」——比一个转圈有用得多 */
.waiting {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
  border-left: 3px solid var(--ti-color-primary);
}

.waiting-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.waiting-title {
  font-size: var(--ti-font-md);
}

.waiting-elapsed {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
  font-variant-numeric: tabular-nums;
}

.progress {
  margin-top: var(--ti-space-3);
  height: 8px;
  border-radius: 999px;
  background: var(--ti-color-bg-subtle, var(--ti-color-bg-hover));
  overflow: hidden;
}

.progress-bar {
  height: 100%;
  background: var(--ti-color-primary);
  border-radius: 999px;
  transition: width var(--ti-motion-fast) ease-out;
}

/* 总量未知（total=0）时走不确定态：不画一条「已完成 0%」的实心条骗人 */
.progress--indeterminate .progress-bar {
  animation: ti-progress-slide 1.4s ease-in-out infinite;
  opacity: 0.6;
}

@keyframes ti-progress-slide {
  0% { transform: translateX(-100%); }
  100% { transform: translateX(100%); }
}

.state-card--expired {
  border-left: 3px solid var(--ti-color-warning);
}

.state-card--insufficient {
  border-left: 3px solid var(--ti-color-warning);
}

.state-card--unavailable {
  border-left: 3px solid var(--ti-color-danger);
}

/* 原因原文：整段保留，不做映射、不截断 */
.reason-text {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-hover);
  font-size: var(--ti-font-md);
  font-weight: 600;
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
