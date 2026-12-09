<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { listCourseTags } from '@/api/governance'
import {
  listCourses,
  listSuggestions,
  reviewSuggestion,
  type SuggestionQuery,
} from '@/api/resource'
import { useAsync } from '@/composables/useAsync'
import { useUserStore } from '@/stores/user'
import type { CourseTagVO, CourseVO, SuggestionVO } from '@/types/api.generated'

/**
 * 课程审批（侧栏名；tasks 6.9.4 / SCN-06 / REQ-25、REQ-26 / AC-31、AC-32 / D-27）。
 *
 * <p><b>提交入口不在本页</b>（2026-12-09 用户裁决）：提交表单移到「课程缺口分析」页的
 * 缺口卡片上（弹窗），因为审批页只有专业负责人等角色进得去，教师从缺口出发提交
 * 不该被路由权限挡住。本页只负责审批与进度查看；课程与标签候选仍在本页加载，
 * 用于列表筛选与 id 回显。
 *
 * <p><b>审批人按钮按角色控制。</b>后端 `CourseUpdateSuggestionController` 的
 * 审批闸门白名单只有 `MAJOR_LEADER`（专业负责人），但 `AuthContext.requireAnyRole`
 * 对 `SYS_ADMIN` 短路放行（spec 4.4 第 4 条 / D-37）——**界面必须同口径**，
 * 否则超管看到一排「待审批」却没有任何按钮（v5.01 修的正是这个）。
 * 自批（`proposerId === 当前用户`）不渲染按钮，这一条**不因超管身份豁免**：
 * 领域不变量 CK-57 在服务端照样 40301。
 * <b>这只是界面可见性，不是安全边界</b>：真正的裁决在服务端角色校验与 CK-57
 * （plan 7.1），前端隐藏只是不让人点到必然失败的按钮。
 *
 * <p><b>课程用下拉而不是手填 id</b>（v4.71 / P-87 的遗留口径延续到列表筛选）：
 * 课程加载失败时筛选下拉为空并给出提示，不静默成「没有课程」。
 * 关联标签 id 在列表里回显成名称（v5.00 / tasks 6.9.17~6.9.18），查不到时回退 `#id`。
 */
const user = useUserStore()

const suggestions = useAsync<SuggestionVO[], SuggestionQuery>((signal, params) =>
  listSuggestions(params ?? {}, signal),
)
// 顶层 ref 才能在模板里自动解包
const state = suggestions.state

/** 课程下拉候选；加载失败时保持空数组并把原因显示出来，不静默成「没有课程」。 */
const courses = ref<CourseVO[]>([])
const coursesError = ref('')

/** 关联技能标签候选：只含启用中的课程技能标签，外部标签与停用项都不在其中。 */
const courseTags = ref<CourseTagVO[]>([])
const tagsError = ref('')

/**
 * 分类排序口径与课程页一致（技能 / 工具 / 工程能力）。
 *
 * <p>同一份词表在两个页面里排出两种顺序，会让人怀疑它们不是同一份数据；
 * `category` 是后端直接下发的中文码值，这里只排序、不翻译。
 */
const query = reactive<SuggestionQuery>({ courseId: '', status: '' })
const reviewingId = ref('')
const reviewReasons = reactive<Record<string, string>>({})
const reviewError = ref('')

const rows = computed<SuggestionVO[]>(() => state.value.data ?? [])

/** 课程名映射：查不到时回显原始 id，不显示空白（空白会让人以为数据丢了）。 */
const courseNames = computed<Record<string, string>>(() => {
  const map: Record<string, string> = {}
  for (const course of courses.value) {
    map[course.id] = course.name
  }
  return map
})

function courseName(courseId: string): string {
  return courseNames.value[courseId] ?? `课程 ${courseId}`
}

/** 标签 id → 名称；停用或已被删掉的标签查不到，由 {@link tagLabel} 回退成 `#id`。 */
const tagNames = computed<Record<string, string>>(() => {
  const map: Record<string, string> = {}
  for (const tag of courseTags.value) {
    map[tag.id] = tag.name
  }
  return map
})

function tagLabel(tagId: string): string {
  return tagNames.value[tagId] ?? `#${tagId}`
}

async function loadCourseTags(): Promise<void> {
  tagsError.value = ''
  try {
    courseTags.value = await listCourseTags()
  } catch (err) {
    // 不吞错：候选拉不到时下拉只剩「不关联标签」，用户会以为自己「选了不关联」，
    // 其实是没得选——必须把原因摆出来并给重试
    courseTags.value = []
    tagsError.value = err instanceof Error ? err.message : '课程技能标签加载失败'
  }
}

async function loadCourses(): Promise<void> {
  coursesError.value = ''
  try {
    const page = await listCourses({ page: 1, size: 100 })
    courses.value = page.list ?? []
  } catch (err) {
    courses.value = []
    coursesError.value = err instanceof Error ? err.message : '课程列表加载失败'
  }
}

/** 后端状态是中文码（待审批 / 已通过 / 已驳回）；已结案不再给动作按钮。 */
const PENDING_STATUS = new Set(['待审批', 'PENDING', 'SUBMITTED'])

/** 超管：spec 4.4 第 4 条，功能权限不受矩阵限制。 */
function isSuperAdmin(): boolean {
  return user.hasRole('SYS_ADMIN')
}

/** 是否本人提交：只用于「负责人不可自批」这一条。 */
function isOwnSubmission(item: SuggestionVO): boolean {
  return item.proposerId !== '' && item.proposerId === user.userId
}

/**
 * 审批按钮：待审批 + （超管任何人，含自己）或（负责人且非本人提交）。
 *
 * <p>顺序不能反：要先判「是不是超管」再判自批——反过来的话，超管自提的行会先被
 * `isOwnSubmission` 挡掉，又会退回 v5.01 那个「看着待审批却点不动」的形态。
 */
function canReview(item: SuggestionVO): boolean {
  if (!PENDING_STATUS.has(item.status)) return false
  if (isSuperAdmin()) return true
  return user.hasRole('MAJOR_LEADER') && !isOwnSubmission(item)
}

async function load(): Promise<void> {
  const params: SuggestionQuery = {}
  if (query.courseId) params.courseId = query.courseId
  if (query.status) params.status = query.status
  await suggestions.run(params)
}

async function review(item: SuggestionVO, decision: 'approve' | 'reject'): Promise<void> {
  if (!canReview(item) || reviewingId.value) return
  const reason = (reviewReasons[item.id] ?? '').trim()
  if (decision === 'reject' && !reason) {
    reviewError.value = '驳回须填写理由'
    return
  }
  reviewError.value = ''
  reviewingId.value = item.id
  try {
    await reviewSuggestion(item.id, { decision, reason })
    await load()
  } catch (err) {
    reviewError.value = err instanceof Error ? err.message : '审批失败'
  } finally {
    reviewingId.value = ''
  }
}

onMounted(() => {
  void loadCourses()
  void loadCourseTags()
  void load()
})
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">课程审批</h2>
      <p class="subtitle">
        提交入口在「课程缺口分析」页的缺口卡片上；本页负责审批与进度查看。
        审批权在专业负责人（系统管理员按超管放行），审批后时间线记录审批人与时间。
      </p>
    </header>

    <section class="panel">
      <header class="panel-head">
        <h3 class="card-title">建议列表</h3>
        <div class="filters">
          <label class="field">
            课程
            <select v-model="query.courseId" class="control">
              <option value="">全部课程</option>
              <option v-for="course in courses" :key="course.id" :value="course.id">
                {{ course.name }}
              </option>
            </select>
          </label>
          <label class="field">
            状态
            <select v-model="query.status" class="control">
              <option value="">全部状态</option>
              <option value="待审批">待审批</option>
              <option value="已通过">已通过</option>
              <option value="已驳回">已驳回</option>
            </select>
          </label>
          <button type="button" class="btn-outline" @click="load()">查询</button>
        </div>
      </header>

      <!-- 候选加载失败不吞错：列表的 id 回显与筛选下拉都依赖这两份数据 -->
      <p v-if="coursesError" class="hint hint--warn" role="status">
        课程列表加载失败：{{ coursesError }}；列表中的课程可能显示为原始 id
        <button type="button" class="btn-link" @click="loadCourses">重试</button>
      </p>
      <p v-if="tagsError" class="hint hint--warn" role="status">
        课程技能标签加载失败：{{ tagsError }}；关联标签可能显示为 #id
        <button type="button" class="btn-link" @click="loadCourseTags">重试</button>
      </p>

      <p v-if="state.error" class="error-note">
        {{ state.error }}
        <button type="button" class="btn-link" @click="load()">重试</button>
      </p>
      <p v-else-if="state.loading" class="state-note">正在加载…</p>
      <p v-else-if="rows.length === 0" class="state-note">无符合条件数据</p>
      <ul v-else class="rows">
        <li v-for="item in rows" :key="item.id" class="row" :data-id="item.id">
          <div class="row-head">
            <span class="suggestion-title">{{ item.content }}</span>
            <span class="badge" :class="item.status === '已通过' ? 'badge--done' : item.status === '已驳回' ? 'badge--reject' : 'badge--pending'">
              {{ item.status }}
            </span>
          </div>
          <p class="basis">依据：{{ item.basis || '未提供' }}</p>
          <ol class="timeline">
            <li>提交人 {{ item.proposerId || '未提供' }}，课程 {{ courseName(item.courseId) }}</li>
            <!-- 关联标签回显成名称：只显示 id 等于把「选了哪个标签」这件事藏起来 -->
            <li v-if="item.relatedSkillTagId">
              关联标签 {{ tagLabel(item.relatedSkillTagId) }}
            </li>
            <li v-if="item.relatedMetricCode">关联指标 {{ item.relatedMetricCode }}</li>
            <li v-if="item.approverId">
              {{ item.status === '已驳回' ? '驳回' : '审批' }}人 {{ item.approverId }}，{{ item.approvedAt || '时间未提供' }}
              <template v-if="item.rejectReason">；理由：{{ item.rejectReason }}</template>
            </li>
            <!-- 只有「有审批权但不是超管」的人，自己的行才需要解释为什么没有按钮 -->
            <li v-else-if="isOwnSubmission(item) && !isSuperAdmin()">
              本人提交，须由他人审批（同一人不可自批）
            </li>
            <li v-else>尚待专业负责人处理</li>
          </ol>

          <div v-if="canReview(item)" class="review">
            <label class="field">
              驳回理由（驳回时必填）
              <input v-model="reviewReasons[item.id]" class="control" type="text" placeholder="通过可留空" />
            </label>
            <button
              type="button"
              class="btn-primary"
              :disabled="reviewingId === item.id"
              @click="review(item, 'approve')"
            >
              通过
            </button>
            <button
              type="button"
              class="btn-outline"
              :disabled="reviewingId === item.id"
              @click="review(item, 'reject')"
            >
              驳回
            </button>
          </div>
        </li>
      </ul>
      <p v-if="reviewError" class="error-note">{{ reviewError }}</p>
    </section>
  </section>
</template>

<style scoped>
.page {
  max-width: var(--ti-content-max-width);
}

.head,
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
.basis,
.timeline {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.card-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.gap-note {
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-info-bg);
  color: var(--ti-color-info-text);
  font-size: var(--ti-font-sm);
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
  margin-top: var(--ti-space-3);
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--ti-space-1);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
  min-width: 0;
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

.btn-primary:disabled {
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-hover);
  border-color: var(--ti-color-border);
  cursor: not-allowed;
}

.btn-outline {
  cursor: pointer;
}

.btn-outline:disabled {
  color: var(--ti-color-text-disabled);
  cursor: not-allowed;
}

.btn-link {
  color: var(--ti-color-primary);
  border: 0;
  background: transparent;
  text-decoration: underline;
  cursor: pointer;
}

/* 候选加载失败用警示色：这会让筛选下拉变空 / id 回显回退，不是普通提示 */
.hint--warn {
  color: var(--ti-color-danger-text);
}

.panel-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.panel-head .filters {
  margin: 0;
}

.rows {
  list-style: none;
  margin: var(--ti-space-3) 0 0;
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
}

.suggestion-title {
  font-size: var(--ti-font-md);
  font-weight: 600;
}

.badge {
  font-size: var(--ti-font-sm);
  border-radius: var(--ti-radius-sm);
  padding: 1px var(--ti-space-2);
}

.badge--pending {
  color: var(--ti-color-warning-text);
  background: var(--ti-color-warning-bg);
}

.badge--done {
  color: var(--ti-color-success-text);
  background: var(--ti-color-success-bg);
}

.badge--reject {
  color: var(--ti-color-danger-text);
  background: var(--ti-color-danger-bg);
}

.timeline {
  padding-left: var(--ti-space-5);
}

.review {
  display: flex;
  align-items: flex-end;
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-3);
  flex-wrap: wrap;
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
