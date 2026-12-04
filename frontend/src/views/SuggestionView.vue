<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  listCourses,
  listSuggestions,
  reviewSuggestion,
  submitSuggestion,
  type SuggestionQuery,
} from '@/api/resource'
import { useAsync } from '@/composables/useAsync'
import { useUserStore } from '@/stores/user'
import type { CourseVO, SuggestionVO } from '@/types/api.generated'

/**
 * 课程更新建议（tasks 6.9.4 / SCN-06 / REQ-25、REQ-26 / AC-31、AC-32 / D-27）。
 *
 * <p><b>依据必填。</b>`basis` 为空时前端即禁用提交，不依赖后端 40001 兜底
 * （AC-31、spec「建议无依据：不允许提交」）。提交人取自身份头，报文里不传
 * proposerId，前端也不展示「代谁提交」的入口。
 *
 * <p><b>审批人按钮按角色控制。</b>后端 `CourseUpdateSuggestionController` 的
 * 审批闸门只认 `MAJOR_LEADER`（专业负责人）；教师可提交不可批，其余角色连
 * 列表动作都不具备审批资格。自批（`proposerId === 当前用户`）也不渲染按钮。
 * <b>这只是界面可见性，不是安全边界</b>：真正的裁决在服务端角色校验与领域
 * 不变量 CK-57（plan 7.1），前端隐藏只是不让人点到必然失败的按钮。
 *
 * <p>从课程缺口页跳转进来时带 `?title=...`，用它预填建议内容，
 * 让「系统归纳的缺口」和「人提交的建议」能对上（tasks 6.9.7）。
 *
 * <p><b>课程用下拉而不是手填 id</b>（v4.71 / P-87）：原表单要求用户输入课程主键，
 * 而课程 id 界面上任何地方都不展示，等于要求用户先去查库。选项来自
 * `GET /resource/courses`（校内课程量级，一次取满即可）；提交时仍传 id，
 * 列表行也把 id 回显成课程名——**只改「怎么选到课程」，不碰审批语义**。
 * 课程加载失败时下拉为空并给出提示，不回退成手输（手输是这条缺陷的来源）。
 */
const route = useRoute()
const user = useUserStore()

const suggestions = useAsync<SuggestionVO[], SuggestionQuery>((signal, params) =>
  listSuggestions(params ?? {}, signal),
)
// 顶层 ref 才能在模板里自动解包
const state = suggestions.state

/** 课程下拉候选；加载失败时保持空数组并把原因显示出来，不静默成「没有课程」。 */
const courses = ref<CourseVO[]>([])
const coursesError = ref('')

const query = reactive<SuggestionQuery>({ courseId: '', status: '' })
const form = reactive({
  courseId: '',
  content: '',
  basis: '',
  relatedSkillTagId: '',
  relatedMetricCode: '',
})
const formError = ref('')
const submitting = ref(false)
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

function canSubmit(): boolean {
  return user.hasRole('TEACHER')
}

/** 审批按钮：仅专业负责人、且非本人提交、且仍待审批。 */
function canReview(item: SuggestionVO): boolean {
  return (
    user.hasRole('MAJOR_LEADER') &&
    item.proposerId !== user.userId &&
    PENDING_STATUS.has(item.status)
  )
}

const gapTitle = computed(() => {
  const value = route.query.title
  return typeof value === 'string' ? value : ''
})

watch(
  gapTitle,
  (value) => {
    if (value && !form.content) {
      form.content = `关于「${value}」的课程更新建议：`
    }
  },
  { immediate: true },
)

const basisMissing = computed(() => !form.basis.trim())

async function load(): Promise<void> {
  const params: SuggestionQuery = {}
  if (query.courseId) params.courseId = query.courseId
  if (query.status) params.status = query.status
  await suggestions.run(params)
}

async function submit(): Promise<void> {
  formError.value = ''
  // 依据必填：前端先拦一次，不把空依据发到服务端
  if (!canSubmit() || !form.courseId.trim() || !form.content.trim() || basisMissing.value) {
    formError.value = '课程、建议内容与依据均为必填，依据为空不得提交'
    return
  }
  submitting.value = true
  try {
    await submitSuggestion({
      courseId: form.courseId.trim(),
      content: form.content.trim(),
      basis: form.basis.trim(),
      relatedSkillTagId: form.relatedSkillTagId.trim(),
      relatedMetricCode: form.relatedMetricCode.trim(),
      decision: '',
      reason: '',
    })
    form.courseId = ''
    form.content = ''
    form.basis = ''
    form.relatedSkillTagId = ''
    form.relatedMetricCode = ''
    await load()
  } catch (err) {
    formError.value = err instanceof Error ? err.message : '提交失败'
  } finally {
    submitting.value = false
  }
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
  void load()
})
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">课程更新建议</h2>
      <p class="subtitle">
        提交须附依据；审批权在专业负责人，教师不可自批（D-27）。审批后时间线记录审批人与时间。
      </p>
    </header>

    <section v-if="gapTitle" class="gap-note" role="status">
      来自课程缺口分析：<strong>{{ gapTitle }}</strong>，已带入建议内容。
    </section>

    <!-- 提交表单仅教师可见：后端 PROPOSERS 仅 TEACHER，前端隐藏不是安全边界（plan 7.1） -->
    <section v-if="canSubmit()" class="panel">
      <h3 class="card-title">提交建议</h3>
      <div class="form-grid">
        <label class="field">
          课程
          <select v-model="form.courseId" class="control" data-test="course-select">
            <option value="">请选择课程</option>
            <option v-for="course in courses" :key="course.id" :value="course.id">
              {{ course.name }}
            </option>
          </select>
        </label>
        <label class="field">
          关联技能标签 id（可选）
          <input v-model="form.relatedSkillTagId" class="control" type="text" />
        </label>
        <label class="field">
          关联指标编码（可选）
          <input v-model="form.relatedMetricCode" class="control" type="text" placeholder="MET-07" />
        </label>
        <label class="field field--wide">
          建议内容
          <textarea v-model="form.content" class="control" rows="2" placeholder="建议调整的课程与内容" />
        </label>
        <label class="field field--wide">
          依据 <span class="required">必填</span>
          <textarea v-model="form.basis" class="control" rows="2" placeholder="关联的技能标签或数据结论" />
        </label>
      </div>
      <div class="form-actions">
        <p v-if="coursesError" class="hint hint--warn" role="status">
          课程列表加载失败：{{ coursesError }}；请稍后刷新再提交
        </p>
        <p v-else-if="basisMissing" class="hint" role="status">提交必须附依据，空依据不得提交</p>
        <button
          type="button"
          class="btn-primary"
          :disabled="basisMissing || !form.courseId.trim() || !form.content.trim() || submitting"
          @click="submit"
        >
          提交建议
        </button>
      </div>
      <p v-if="formError" class="error-note">{{ formError }}</p>
    </section>
    <p v-else class="hint">
      当前角色不可提交建议（后端仅教师可提交）；此提示只是界面可见性控制，不是安全边界。
    </p>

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
            <li>提交人 {{ item.proposerId || '未提供' }} · 课程 {{ courseName(item.courseId) }}</li>
            <li v-if="item.approverId">
              {{ item.status === '已驳回' ? '驳回' : '审批' }}人 {{ item.approverId }} ·
              {{ item.approvedAt || '时间未提供' }}
              <template v-if="item.rejectReason"> · 理由：{{ item.rejectReason }}</template>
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
.gap-note,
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

.form-grid,
.filters {
  display: flex;
  align-items: flex-end;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
  margin-top: var(--ti-space-3);
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--ti-space-1);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
  min-width: 0;
}

.field--wide {
  grid-column: 1 / -1;
}

.required {
  color: var(--ti-color-danger-text);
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

textarea.control {
  resize: vertical;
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
  padding: 0 var(--ti-space-1);
  text-decoration: underline;
  cursor: pointer;
}

.form-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-3);
}

.form-actions .hint {
  margin: 0 auto 0 0;
  color: var(--ti-color-warning-text);
}

/* 课程加载失败用警示色：这是「选不了课程」的阻塞态，不是普通提示 */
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
