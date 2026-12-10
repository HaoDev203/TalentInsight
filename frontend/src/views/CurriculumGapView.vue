<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { GapParams } from '@/api/gap'
import { listCourseTags } from '@/api/governance'
import { listCourses, submitSuggestion } from '@/api/resource'
import { DEFAULT_RANGE_LABEL, useFilterStore } from '@/stores/filter'
import { GAP_STATUS_LABEL, useGapStore } from '@/stores/gap'
import { useUserStore } from '@/stores/user'
import type { CourseTagVO, CourseVO, GapDirectionVO } from '@/types/api.generated'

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
 * <p><b>缺口结论不进入单据流程</b>：页内没有「确认 / 审批」类按钮。提交建议的入口
 * 直接放在缺口卡片上（弹窗表单，2026-12-09 用户裁决：提交不该放在审批页——
 * 审批页只有专业负责人等角色进得去，教师从缺口出发提交不该被路由权限挡住），
 * 带上缺口标题预填建议内容，让「系统归纳的缺口」和「人提交的建议」能对上
 * （tasks 6.9.7）。提交权口径与建议审批页一致：教师，超管按 spec 4.4 第 4 条放行。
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
const filter = useFilterStore()

/**
 * 顶栏区间是 `YYYY-MM-DD`，后端只收 `yyyy-MM`（`AnalysisFilters.month`，AC-13）。
 *
 * <p><b>首屏必须有值</b>：v4.65 已把 1.5.5 的判据从「时间窗默认为空」订正为
 * 「默认为近 12 个自然月，既不得缺省为空、也不得预填全部时间」。本页此前自己开了
 * 一套空值、没接 `stores/filter.ts`，于是进来就带着空 `from` 发请求，
 * 被后端按 AC-13 顶回一条红字——不是「模型不可用」，是**页面没按判据取默认值**。
 */
function monthOf(value: string | null): string {
  return value ? value.slice(0, 7) : ''
}

/**
 * 区域筛选已从界面隐藏（2026-12-10 用户裁决：无输入入口即始终走服务端默认口径）；
 * `region` 参数分支保留在 currentParams 里，恢复入口时只需把输入框加回模板。
 */
const filters = reactive({
  region: '',
  from: monthOf(filter.state.startDate),
  to: monthOf(filter.state.endDate),
  topN: 50,
})

/** 起止月份齐备才允许发起：缺一个就是 AC-13 的非法请求，不做「发了再让后端拒」。 */
const hasWindow = computed(() => Boolean(filters.from.trim() && filters.to.trim()))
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
  // 时间窗不齐就是非法请求（AC-13）；按钮此时已禁用，这里是第二道闸，别把 40001 交给用户去读
  if (!hasWindow.value) return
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

/**
 * tagId → 标签名：基线（courseTags）加载后，卡片 chip 与下钻标题直接显示名字，
 * 不再让人对着 46 / 80 这样的数字 ID 猜含义。
 *
 * <p>找不到时回退 `#id` 显式呈现原始依据——基线加载失败、标签已停用、
 * 或后端下发了基线之外的 id 时，宁可见到「#102」也不能编一个名字（BI-12）。
 */
const tagNameMap = computed(() => {
  const map = new Map<string, string>()
  for (const tag of courseTags.value) map.set(tag.id, tag.name)
  return map
})

function tagLabel(tagId: string): string {
  return tagNameMap.value.get(tagId) ?? `#${tagId}`
}

function openDrill(index: number, tagId: string): void {
  activeGapIndex.value = index
  activeTagId.value = tagId
}

/* ---- 提交课程更新建议（弹窗）：字段与口径与建议审批页原表单一致 ---- */

/** 分类排序口径与课程页、建议审批页一致（技能 / 工具 / 工程能力）。 */
const TAG_CATEGORIES = ['技能', '工具', '工程能力']

const suggestOpen = ref(false)
const suggestNotice = ref('')
const suggestError = ref('')
const submitting = ref(false)

/** 课程下拉候选；加载失败时保持空数组并把原因显示出来，不静默成「没有课程」。 */
const courses = ref<CourseVO[]>([])
const coursesError = ref('')

/** 关联技能标签候选：只含启用中的课程技能标签，与建议审批页同一闭集。 */
const courseTags = ref<CourseTagVO[]>([])
const tagsError = ref('')

const suggestForm = reactive({
  courseId: '',
  content: '',
  basis: '',
  relatedSkillTagId: '',
  relatedMetricCode: '',
})

/** 依据必填：为空时禁用提交，不依赖后端 40001 兜底（AC-31）。 */
const basisMissing = computed(() => !suggestForm.basis.trim())

/** 提交权：教师；系统管理员按超管放行（spec 4.4 第 4 条，与建议审批页同口径）。 */
function canSubmit(): boolean {
  return user.hasRole('TEACHER', 'SYS_ADMIN')
}

/** 下拉按分类分组；空分类归到「未分类」而不是丢掉——丢了就等于这条标签选不到。 */
const suggestTagGroups = computed<{ key: string; items: CourseTagVO[] }[]>(() => {
  const map = new Map<string, CourseTagVO[]>()
  for (const tag of courseTags.value) {
    const key = tag.category || '未分类'
    const bucket = map.get(key) ?? []
    bucket.push(tag)
    map.set(key, bucket)
  }
  const rank = (key: string): number => {
    const index = TAG_CATEGORIES.indexOf(key)
    return index < 0 ? TAG_CATEGORIES.length : index
  }
  return [...map.entries()]
    .sort((left, right) => rank(left[0]) - rank(right[0]))
    .map(([key, items]) => ({ key, items }))
})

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

async function loadCourseTags(): Promise<void> {
  tagsError.value = ''
  try {
    courseTags.value = await listCourseTags()
  } catch (err) {
    courseTags.value = []
    tagsError.value = err instanceof Error ? err.message : '课程技能标签加载失败'
  }
}

/** 打开提交弹窗：预填缺口标题，让「系统归纳的缺口」和「人提交的建议」对上（tasks 6.9.7）。 */
function openSuggest(direction: GapDirectionVO): void {
  suggestForm.courseId = ''
  suggestForm.content = `关于「${direction.title}」的课程更新建议：`
  suggestForm.basis = ''
  suggestForm.relatedSkillTagId = ''
  suggestForm.relatedMetricCode = ''
  suggestError.value = ''
  suggestOpen.value = true
}

function closeSuggest(): void {
  suggestOpen.value = false
  suggestError.value = ''
}

async function submitSuggest(): Promise<void> {
  if (submitting.value) return
  if (!suggestForm.courseId.trim() || !suggestForm.content.trim() || basisMissing.value) {
    suggestError.value = '课程、建议内容与依据均为必填'
    return
  }
  submitting.value = true
  suggestError.value = ''
  try {
    await submitSuggestion({
      courseId: suggestForm.courseId.trim(),
      content: suggestForm.content.trim(),
      basis: suggestForm.basis.trim(),
      relatedSkillTagId: suggestForm.relatedSkillTagId.trim(),
      relatedMetricCode: suggestForm.relatedMetricCode.trim(),
      decision: '',
      reason: '',
    })
    suggestOpen.value = false
    suggestNotice.value = '建议已提交，待专业负责人审批；可在「课程审批」页查看审批进度。'
  } catch (err) {
    suggestError.value = err instanceof Error ? err.message : '提交失败'
  } finally {
    submitting.value = false
  }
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

/**
 * 顶栏改了区间：同步到筛选栏，但**不自动重算**。
 *
 * <p>看板与分析页改顶栏即重跑，是因为它们只读聚合数；本页每跑一次就是一次异步任务、
 * 一次真实模型调用（约 1000 token）。悄悄替用户花这笔钱不合适——让它落到「点分析」那一下。
 */
watch(
  () => `${filter.state.startDate ?? ''}|${filter.state.endDate ?? ''}`,
  () => {
    filters.from = monthOf(filter.state.startDate)
    filters.to = monthOf(filter.state.endDate)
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
  // **课程列表只为「提交课程更新建议」的表单而取，不能提交的角色不请求它。**
  // `GET /resource/courses` 的 `CourseController.READERS` 是「专业负责人 + 教师」，
  // 而本页在 spec 4.4「课程缺口分析（查看结论）」里数据分析员是 **○（仅聚合）**：
  // 无条件加载会让该角色一进页面就收到 40301，顶部挂一条与「看结论」毫无关系的红条
  // （2026-12-10 用户实测截图）。提交权由 `canSubmit()` 判定，与按钮的 `v-if` 同源。
  //
  // `loadCourseTags()` 不在此列：课程技能标签对数据分析员可读（TagController.courseTags
  // 含 DATA_ANALYST），下钻标题与卡片 chip 都要用它把 tagId 翻成名字。
  if (canSubmit()) void loadCourses()
  void loadCourseTags()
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
        选择时间范围与数量上限，分析课程缺口方向；点依据标签可查看明细，
        并可在缺口卡片上直接提交课程更新建议。
      </p>
    </header>

    <p v-if="suggestNotice" class="notice" role="status">{{ suggestNotice }}</p>

    <section class="panel filters" aria-label="缺口筛选">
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
      <button type="button" class="btn-primary" :disabled="!hasWindow" @click="analyze">分析</button>
      <p class="hint" data-window-note>
        时间范围默认跟随顶栏的全局筛选（{{ DEFAULT_RANGE_LABEL }}），也可在此改成具体月份；
        起止月份必填，留空无法发起分析。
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
        分析任务超过保留时限（约 10 分钟）后本次结果无法查看；
        这不代表本校没有缺口，重新发起分析即可。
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
              :title="`标签 ID：${tagId}`"
              @click="openDrill(index, tagId)"
            >
              {{ tagLabel(tagId) }}
            </button>
          </div>

          <p class="courses">部分覆盖的课程：{{ courseText(direction.partiallyCoveredCourses) }}</p>
          <button
            v-if="canSubmit()"
            type="button"
            class="btn-suggest"
            @click="openSuggest(direction)"
          >
            提交课程更新建议
          </button>
        </article>
      </div>

      <section v-if="activeTagId" class="drill" aria-label="标签下钻明细">
        <h3 class="card-title">下钻：{{ tagLabel(activeTagId) }}</h3>
        <ul class="detail">
          <li v-for="[key, value] in visibleDetail(detailEntries)" :key="key">
            <span class="detail-key">{{ detailLabel(key) }}</span>
            <span class="detail-value">{{ value }}</span>
          </li>
        </ul>
        <p class="boundary">
          教师视图仅显示岗位数、企业数、标签数等汇总数据，不显示企业名称、企业标识、
          原文链接等可定位到具体企业的信息。
        </p>
        <p class="hint">下钻明细来自本次分析的汇总依据，不提供逐条岗位链接。</p>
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
        本次未输出缺口清单，不能据此得出本校不缺课的结论。
        请先补齐课程技能标签基线，或放宽筛选范围后再分析。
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
        本次未得出结论；热度与紧缺结果仍可正常查看，既有课程更新建议不受影响。
      </p>
      <button type="button" class="btn-retry" @click="retry">重试</button>
    </section>

    <p v-else class="state-note">请设置筛选条件并发起分析</p>

    <!-- 提交课程更新建议：弹窗承载，教师与超管可见（提交权口径见 canSubmit） -->
    <div v-if="suggestOpen" class="mask" @click.self="closeSuggest()">
      <div class="dialog" role="dialog" aria-modal="true" aria-label="提交课程更新建议">
        <header class="dialog-head">
          <h3 class="dialog-title">提交课程更新建议</h3>
          <button
            type="button"
            class="btn-close"
            aria-label="关闭提交建议弹窗"
            @click="closeSuggest()"
          >
            ×
          </button>
        </header>
        <p class="hint">提交须附依据；建议将由专业负责人审批，提交后可在「课程审批」页查看进度。</p>
        <div class="dialog-grid">
          <label class="field">
            课程
            <select v-model="suggestForm.courseId" class="control" data-test="course-select">
              <option value="">请选择课程</option>
              <option v-for="course in courses" :key="course.id" :value="course.id">
                {{ course.name }}
              </option>
            </select>
          </label>
          <label class="field">
            关联技能标签（可选）
            <select v-model="suggestForm.relatedSkillTagId" class="control" data-test="skill-tag-select">
              <option value="">不关联标签</option>
              <optgroup v-for="group in suggestTagGroups" :key="group.key" :label="group.key">
                <option v-for="tag in group.items" :key="tag.id" :value="tag.id">
                  {{ tag.name }}
                </option>
              </optgroup>
            </select>
          </label>
          <label class="field">
            关联指标编码（可选）
            <input v-model="suggestForm.relatedMetricCode" class="control" type="text" placeholder="MET-07" />
          </label>
          <label class="field field--wide">
            建议内容
            <textarea v-model="suggestForm.content" class="control" rows="2" placeholder="建议调整的课程与内容" />
          </label>
          <label class="field field--wide">
            依据 <span class="required">必填</span>
            <textarea v-model="suggestForm.basis" class="control" rows="2" placeholder="关联的技能标签或数据结论" />
          </label>
        </div>
        <p v-if="tagsError" class="hint hint--warn" role="status">
          课程技能标签加载失败：{{ tagsError }}；此时只能提交「不关联标签」的建议
          <button type="button" class="btn-link" @click="loadCourseTags">重试</button>
        </p>
        <p v-if="coursesError" class="hint hint--warn" role="status">
          课程列表加载失败：{{ coursesError }}；请稍后重试
          <button type="button" class="btn-link" @click="loadCourses">重试</button>
        </p>
        <p v-if="suggestError" class="error-note" role="alert">{{ suggestError }}</p>
        <footer class="dialog-foot">
          <button type="button" class="btn-outline" @click="closeSuggest()">取消</button>
          <button
            type="button"
            class="btn-primary"
            data-test="suggest-submit"
            :disabled="basisMissing || !suggestForm.courseId.trim() || !suggestForm.content.trim() || submitting"
            @click="submitSuggest"
          >
            {{ submitting ? '提交中…' : '提交建议' }}
          </button>
        </footer>
      </div>
    </div>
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

/* 控件与 .tag-drill（行内下钻标题）保留自身尺寸；按钮的尺寸由 content-pages.css 统一接管 */
.control,
.tag-drill {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text);
  border-radius: var(--ti-radius-sm);
  border: 1px solid var(--ti-color-border-strong);
  background: var(--ti-color-bg-elevated);
  padding: var(--ti-space-2) var(--ti-space-3);
}

.btn-primary,
.btn-outline,
.btn-retry,
.btn-cancel,
.btn-suggest {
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

/* 时间窗不齐时禁用：不把 AC-13 的 40001 丢给用户去读 */
.btn-primary:disabled {
  opacity: 0.5;
  cursor: not-allowed;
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

/* chip 显示标签名后长度不可控（如「Elasticsearch 搜索与倒排」）：超长省略，
   原始 ID 放在 title 提示里，不挤爆卡片 */
.tag-drill {
  color: var(--ti-color-primary);
  max-width: 180px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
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

/* 提交成功提示：与页内 hint 同节奏，绿色确认 */
.notice {
  margin: 0 0 var(--ti-space-4);
  padding: var(--ti-space-2) var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-success-bg);
  color: var(--ti-color-success-text);
  font-size: var(--ti-font-sm);
}

/* ---- 提交建议弹窗：与全站弹层同源（mask + 面板 + 头/体/脚） ---- */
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
  max-width: 640px;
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

.dialog-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-3);
}

.field--wide {
  grid-column: 1 / -1;
}

.required {
  margin-left: var(--ti-space-1);
  color: var(--ti-color-danger-text);
}

textarea.control {
  resize: vertical;
}

.hint--warn {
  margin-top: var(--ti-space-2);
  color: var(--ti-color-danger-text);
}

.btn-link {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-primary);
  border: 0;
  background: transparent;
  padding: 0 var(--ti-space-1);
  text-decoration: underline;
  cursor: pointer;
}

.dialog-foot {
  display: flex;
  justify-content: flex-end;
  gap: var(--ti-space-2);
  margin-top: var(--ti-space-4);
}

@media (max-width: 560px) {
  .dialog {
    max-width: 92vw;
  }

  .dialog-grid {
    grid-template-columns: 1fr;
  }
}
</style>
