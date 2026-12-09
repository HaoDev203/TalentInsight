<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { listCourseTags } from '@/api/governance'
import {
  createCourse,
  createKnowledgePoint,
  deleteCourse,
  listCourses,
  listKnowledgePoints,
  updateKnowledgePoint,
} from '@/api/resource'
import type { PageParams } from '@/api/request'
import { useAsync } from '@/composables/useAsync'
import type { CoursePageVO, CourseTagVO, CourseVO, KnowledgePointVO } from '@/types/api.generated'

/**
 * 课程与知识技能点（tasks 6.9.2 / 6.9.12 / SCN-06 / REQ-23 / AC-29、AC-59 / D-32）。
 *
 * <p><b>左侧课程树 / 右侧知识点树</b>：课程选中后才按 `courseId` 取技能点
 * （`GET /resource/knowledge-points` 的 courseId 是必填参数），不预取全部课程的点。
 * 知识点按编码前缀分组成两级树，标签对应关系逐条可见，支持一次挂多个标签。
 *
 * <p><b>未关联标签必须单独标出</b>：`tagCount=0` / `tagIds` 为空 / `tagState`
 * 标记为未关联时，显示「未关联标签」徽标，并说明它不计入覆盖率分母（AC-59、
 * D-32），不能混在已关联列表里让它看起来像「已覆盖」。
 *
 * <p><b>v4.94（P-97）补两处入口</b>：① 左侧「新建课程」走 `POST /resource/courses`，
 * 字段取 spec B.7 五项，**不设 `code` 输入框**（后端不采纳该字段，填了会被静默丢弃）；
 * ② 技能点的标签从 `GET /governance/tags/course-tags` 多选（与标签映射页同一闭集，
 * 只含启用中的课程技能标签），界面上看到名称、报文里传 id——手输主键的时代结束。
 * 一条标签都不勾仍可提交，按 AC-59 显式标「未关联标签」，不把它变成隐式必填。
 *
 * <p><b>v4.95：技能点分「新建 / 编辑标签」两态。</b>改造前把两件事耦在一个表单里——
 * 想改一个标签，也必须先想出一个合法编码（`^KP-[A-Z]{2,6}-\d{2}$`）和一个名称，
 * 等于「改属性必须重建对象」。现在列表每条带「改标签」，点开后编码 / 名称只读、
 * 标签按该点现有 `tagIds` 预勾，保存走 `PUT /resource/knowledge-points/{id}`。
 * 提交的是**目标集合**而不是增量：解除靠「没勾」表达，前端不自己算差集——
 * 页面与后端各算一遍，两次保存之后就会分叉，而且不会报错。
 *
 * <p>登记偏差：课程修改端点本期只能改状态（P-64），本页不提供改名/学分/学时编辑；
 * 标签只挂在知识技能点上，课程本身不挂（spec B.7 只有这一条多值关系）；
 * 覆盖率是项目案例页的页内 Tab（plan 6.3 第 3 条），不在此另开入口。
 */
const courses = useAsync<CoursePageVO, PageParams>((signal, params) =>
  listCourses(params ?? {}, signal),
)
const kps = useAsync<KnowledgePointVO[], string>((signal, courseId) =>
  listKnowledgePoints(courseId ?? '', signal),
)
// 顶层 ref 才能在模板里自动解包
const coursesState = courses.state
const kpState = kps.state

const selectedCourseId = ref('')
const form = reactive({ code: '', name: '', tagIds: [] as string[] })
const formError = ref('')
const submitting = ref(false)
/**
 * 非空＝编辑态（改这个技能点的标签），为空＝新建态。
 *
 * <p>用「正在编辑的那条」而不是一个 `mode` 字符串：两种态唯一的差别就是「有没有原记录」，
 * 多存一个布尔值就有第三种组合（改了记录却没进编辑态）的可能，而那种状态没人测。
 */
const editingPoint = ref<KnowledgePointVO | null>(null)

/** 课程技能标签候选（只含启用中的课程标签，外部标签与停用项都不在其中）。 */
const tags = ref<CourseTagVO[]>([])
const tagsError = ref('')

/** 新建课程弹窗：字段取 spec B.7，**没有 `code`**——后端不采纳（P-64）。 */
const courseFormOpen = ref(false)
const courseForm = reactive({ name: '', major: '', credit: '', hours: '', status: '在用' })
const courseError = ref('')
const courseSubmitting = ref(false)

/** 技能点弹窗：新建态与「改标签」编辑态共用一个弹层，差别只在 editingPoint 是否非空。 */
const kpFormOpen = ref(false)

/**
 * 正在删除的课程 id（v4.96）。非空即该行按钮变「删除中…」并禁用——
 * 连点两次会发出两个 DELETE，第二个拿 404 回来，把「已经删掉了」显示成一次失败。
 */
const deletingCourseId = ref<string | null>(null)
const deleteError = ref('')

function selectCourse(id: string): void {
  selectedCourseId.value = id
  // 换课程就退出编辑态：否则表单里留着上一门课某个技能点的编码，
  // 保存时会变成一个「把 A 课的标签改到 B 课」的请求，而后端按库里的 courseId 处理，
  // 结果既不是用户看到的、也不是他想要的
  cancelEdit()
  void kps.run(id)
}

/** 关闭新建课程弹窗，顺带清掉上次提交留下的报错。 */
function closeCourseForm(): void {
  courseFormOpen.value = false
  courseError.value = ''
}

/** 打开技能点弹窗（新建态）：先回到空白表单，再掀开弹层。 */
function openKpCreate(): void {
  cancelEdit()
  kpFormOpen.value = true
}

/** 关闭技能点弹窗：编辑态同时复位成新建态，新建态只是收起。 */
function closeKpForm(): void {
  cancelEdit()
}

watch(
  () => coursesState.value.data?.list,
  (list) => {
    if (!list || list.length === 0) {
      selectedCourseId.value = ''
      return
    }
    if (!list.some((course) => course.id === selectedCourseId.value)) {
      selectCourse(list[0].id)
    }
  },
  { immediate: true },
)

function groupKey(code: string): string {
  const parts = code.split('-')
  return parts.length >= 3 ? parts.slice(0, -1).join('-') : code || '未分组'
}

const groups = computed<{ key: string; items: KnowledgePointVO[] }[]>(() => {
  const map = new Map<string, KnowledgePointVO[]>()
  for (const kp of kpState.value.data ?? []) {
    const key = groupKey(kp.code)
    const bucket = map.get(key) ?? []
    bucket.push(kp)
    map.set(key, bucket)
  }
  return [...map.entries()].map(([key, items]) => ({ key, items }))
})

const selectedCourseName = computed(
  () =>
    coursesState.value.data?.list.find((course) => course.id === selectedCourseId.value)?.name ??
    '未选择课程',
)

/** 标签按分类维度分组：顺序与 spec B.8「分类维度」一致，未知维度排最后。 */
const TAG_CATEGORIES = ['技能', '工具', '工程能力']

const tagGroups = computed<{ key: string; items: CourseTagVO[] }[]>(() => {
  const map = new Map<string, CourseTagVO[]>()
  for (const tag of tags.value) {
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

/**
 * 标签 id → 名称。
 *
 * <p>查不到时回退成原始 id 而不是空串：停用标签会从候选集里消失，但历史上已经挂上的
 * 关系仍然存在，显示空值会让「挂了 1 个标签」与「标签已停用」看起来一样。
 */
function tagName(id: string): string {
  return tags.value.find((tag) => tag.id === id)?.name ?? id
}

function isUnlinked(kp: KnowledgePointVO): boolean {
  return (
    kp.tagCount === 0 ||
    kp.tagIds.length === 0 ||
    /(未关联|UNLINKED|NONE)/i.test(kp.tagState ?? '')
  )
}

async function submitCourse(): Promise<void> {
  courseError.value = ''
  const credit = Number(courseForm.credit)
  const hours = Number(courseForm.hours)
  // 先在前端拦一遍：这些错后端也会返 40001，但让用户点一次才知道「专业没填」是白跑一趟
  if (!courseForm.name.trim()) {
    courseError.value = '课程名称不能为空'
    return
  }
  if (!courseForm.major.trim()) {
    courseError.value = '适用专业不能为空'
    return
  }
  if (!Number.isFinite(credit) || credit <= 0) {
    courseError.value = '学分必须大于 0'
    return
  }
  if (!Number.isInteger(hours) || hours <= 0) {
    courseError.value = '学时必须为大于 0 的整数'
    return
  }
  courseSubmitting.value = true
  try {
    await createCourse({
      name: courseForm.name.trim(),
      major: courseForm.major.trim(),
      credit,
      hours,
      status: courseForm.status,
    })
    courseForm.name = ''
    courseForm.major = ''
    courseForm.credit = ''
    courseForm.hours = ''
    courseForm.status = '在用'
    courseFormOpen.value = false
    await courses.run({ page: 1, size: 100 })
  } catch (err) {
    courseError.value = err instanceof Error ? err.message : '新建课程失败'
  } finally {
    courseSubmitting.value = false
  }
}

/**
 * 删除课程（v4.96 / tasks 6.9.14；AC-74）。
 *
 * <p><b>确认框必须在前、且必须说清代价</b>：后端删的是整门课连同它下面的技能点，
 * 点一下就没了的不是一行数据。只说「确定删除吗」等于让人在不知道后果的情况下点确定。
 *
 * <p><b>取消就是取消</b>：`confirm` 返回 false 时直接 return，连请求都不发——
 * 「先发请求、失败再回滚」在这里没有回滚路径（软删已经落库）。
 *
 * <p>删掉的正是当前选中课程时，右侧技能点要一起清空：`kps` 里的 data 仍指向上一次
 * 查询结果，不清就会在「课程已删」的页面上继续列出已删课程的技能点。
 */
async function requestDelete(course: CourseVO): Promise<void> {
  deleteError.value = ''
  const confirmed = window.confirm(
    `删除课程「${course.name}」？该课程下的知识技能点会一并失效，覆盖率分母同步减少。`,
  )
  if (!confirmed) {
    return
  }
  deletingCourseId.value = course.id
  try {
    await deleteCourse(course.id)
    if (course.id === selectedCourseId.value) {
      // 退出编辑态：正在改的那条技能点已经跟着课程一起删了
      cancelEdit()
      selectedCourseId.value = ''
      kps.reset()
    }
    await courses.run({ page: 1, size: 100 })
  } catch (err) {
    // 不吞错：服务端说「课程不存在」或「同名占用」，都得让人看到原文
    deleteError.value = err instanceof Error ? err.message : '删除课程失败'
  } finally {
    deletingCourseId.value = null
  }
}

/** 进入编辑态：编码 / 名称带出来只读显示，标签按该点现有 `tagIds` 预勾，并掀开弹层。 */
function startEdit(point: KnowledgePointVO): void {
  formError.value = ''
  editingPoint.value = point
  form.code = point.code
  form.name = point.name
  form.tagIds = [...point.tagIds]
  kpFormOpen.value = true
}

/** 退出编辑态并收起弹窗，回到「新建技能点」的初始状态。 */
function cancelEdit(): void {
  editingPoint.value = null
  form.code = ''
  form.name = ''
  form.tagIds = []
  formError.value = ''
  kpFormOpen.value = false
}

async function submitKnowledgePoint(): Promise<void> {
  formError.value = ''
  const editing = editingPoint.value
  if (!selectedCourseId.value) {
    formError.value = '请先选择课程'
    return
  }
  // 只有新建才需要编码与名称：编辑态它们来自库里，多拦一次等于把「改标签」重新绑回「重建对象」
  if (!editing && (!form.code.trim() || !form.name.trim())) {
    formError.value = '请先选择课程，并填写技能点编码与名称'
    return
  }
  submitting.value = true
  try {
    if (editing) {
      // 目标集合：没勾的就是要解除的。不在这里算差集——页面与后端各算一遍，
      // 两次保存之后状态就会分叉，而且不会报错
      await updateKnowledgePoint(editing.id, {
        code: form.code.trim(),
        name: form.name.trim(),
        tagIds: [...form.tagIds],
      })
      cancelEdit()
    } else {
      await createKnowledgePoint({
        courseId: selectedCourseId.value,
        code: form.code.trim(),
        name: form.name.trim(),
        tagIds: [...form.tagIds],
      })
      form.code = ''
      form.name = ''
      form.tagIds = []
      kpFormOpen.value = false
    }
    await kps.run(selectedCourseId.value)
  } catch (err) {
    formError.value = err instanceof Error
      ? err.message
      : editing
        ? '保存标签失败'
        : '新增技能点失败'
  } finally {
    submitting.value = false
  }
}

async function loadTags(): Promise<void> {
  tagsError.value = ''
  try {
    tags.value = await listCourseTags()
  } catch (err) {
    // 不吞错：候选拉不到就等于「一个标签都没有」，那会让用户以为标签库是空的，
    // 进而把技能点提交成「未关联标签」——这里必须把失败原因摆出来，并允许重试
    tagsError.value = err instanceof Error ? err.message : '加载课程技能标签失败'
  }
}

onMounted(() => {
  void courses.run({ page: 1, size: 100 })
  void loadTags()
})
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">课程与知识点</h2>
      <p class="subtitle">
        左侧课程、右侧知识技能点树；未关联课程技能标签的技能点单独标出，不计入覆盖率分母（AC-59）。
      </p>
    </header>

    <div class="layout">
      <section class="pane" aria-label="课程列表">
        <header class="pane-head">
          <h3 class="card-title">课程（{{ coursesState.data?.total ?? '0' }}）</h3>
          <button
            type="button"
            class="btn-primary"
            data-test="course-form-toggle"
            @click="courseFormOpen = true"
          >
            新建课程
          </button>
        </header>

        <p v-if="deleteError" class="error-note">
          删除失败：{{ deleteError }}
        </p>
        <p v-if="coursesState.error" class="error-note">
          {{ coursesState.error }}
          <button type="button" class="btn-link" @click="courses.run({ page: 1, size: 100 })">重试</button>
        </p>
        <p v-else-if="coursesState.loading" class="state-note">正在加载…</p>
        <p v-else-if="(coursesState.data?.list ?? []).length === 0" class="state-note">无符合条件数据</p>
        <ul v-else class="course-list">
          <li v-for="course in coursesState.data?.list ?? []" :key="course.id" class="course-row">
            <button
              type="button"
              class="btn-course"
              :aria-pressed="selectedCourseId === course.id"
              @click="selectCourse(course.id)"
            >
              {{ course.name }}
              <span class="course-meta">{{ course.major || '未设专业' }}，{{ course.status }}</span>
            </button>
            <button
              type="button"
              class="btn-link btn-link--danger"
              data-test="course-delete"
              :disabled="deletingCourseId === course.id"
              @click="requestDelete(course)"
            >
              {{ deletingCourseId === course.id ? '删除中…' : '删除' }}
            </button>
          </li>
        </ul>
      </section>

      <section class="pane" aria-label="知识技能点树">
        <header class="pane-head">
          <h3 class="card-title">{{ selectedCourseName }}：知识技能点</h3>
          <div class="pane-actions">
            <button
              type="button"
              class="btn-outline"
              :disabled="!selectedCourseId"
              @click="kps.run(selectedCourseId)"
            >
              刷新技能点
            </button>
            <button
              type="button"
              class="btn-primary"
              data-test="kp-create"
              :disabled="!selectedCourseId"
              @click="openKpCreate()"
            >
              新建技能点
            </button>
          </div>
        </header>

        <p v-if="kpState.error" class="error-note">
          {{ kpState.error }}
          <button type="button" class="btn-link" @click="kps.run(selectedCourseId)">重试</button>
        </p>
        <p v-else-if="kpState.loading" class="state-note">正在加载…</p>
        <p v-else-if="groups.length === 0" class="state-note">
          该课程尚未维护知识技能点；这不等于「已覆盖」，覆盖率分母仍为空。
        </p>
        <ul v-else class="tree">
          <li v-for="group in groups" :key="group.key" class="group">
            <span class="group-key">{{ group.key }}</span>
            <ul class="nodes">
              <li v-for="kp in group.items" :key="kp.id" class="node">
                <div class="node-head">
                  <span class="kp-code">{{ kp.code }}</span>
                  <span class="kp-name">{{ kp.name }}</span>
                  <span v-if="isUnlinked(kp)" class="badge badge--unlinked">未关联标签</span>
                  <span v-else class="badge badge--linked">已关联 {{ kp.tagCount }} 个标签</span>
                  <button
                    type="button"
                    class="btn-link"
                    data-test="kp-edit"
                    @click="startEdit(kp)"
                  >
                    改标签
                  </button>
                </div>
                <p class="kp-tags">
                  标签：{{ kp.tagIds.length > 0 ? kp.tagIds.map(tagName).join('、') : '无' }}
                  <template v-if="isUnlinked(kp)">，不计入覆盖率分母（D-32）</template>
                </p>
              </li>
            </ul>
          </li>
        </ul>

        <form v-if="kpFormOpen" class="kp-form" @submit.prevent="submitKnowledgePoint">
          <h4 class="sub-title">
            {{
              editingPoint
                ? `改标签：${editingPoint.code} ${editingPoint.name}`
                : '新增技能点（可挂多标签）'
            }}
          </h4>
          <div class="form-row">
            <template v-if="editingPoint">
              <p class="field">
                编码
                <span class="control control--readonly" data-test="kp-edit-code">
                  {{ editingPoint.code }}
                </span>
              </p>
              <p class="field">
                名称
                <span class="control control--readonly" data-test="kp-edit-name">
                  {{ editingPoint.name }}
                </span>
              </p>
            </template>
            <template v-else>
              <label class="field">
                编码
                <input
                  v-model="form.code"
                  class="control"
                  data-test="kp-code"
                  type="text"
                  placeholder="KP-GE-01"
                />
              </label>
              <label class="field">
                名称
                <input
                  v-model="form.name"
                  class="control"
                  data-test="kp-name"
                  type="text"
                  placeholder="需求分析"
                />
              </label>
            </template>
          </div>

          <fieldset class="tag-picker">
            <legend class="tag-legend">
              <template v-if="editingPoint">
                关联课程技能标签（取消勾选＝解除该关联；一条都不勾＝回到「未关联标签」）
              </template>
              <template v-else>
                关联课程技能标签（可多选；一条都不选＝未关联，不计入覆盖率分母）
              </template>
            </legend>
            <p v-if="tagsError" class="error-note">
              {{ tagsError }}
              <button type="button" class="btn-link" @click="loadTags">重试</button>
            </p>
            <p v-else-if="tags.length === 0" class="state-note">
              课程技能标签库为空：请先在「标签映射」页维护课程技能标签，再回来挂标签。
            </p>
            <div v-else class="tag-groups">
              <div v-for="group in tagGroups" :key="group.key" class="tag-group">
                <span class="group-key">{{ group.key }}</span>
                <span class="tag-options">
                  <label v-for="tag in group.items" :key="tag.id" class="tag-option">
                    <input
                      v-model="form.tagIds"
                      data-test="kp-tag"
                      type="checkbox"
                      :value="tag.id"
                    />
                    {{ tag.name }}
                  </label>
                </span>
              </div>
            </div>
          </fieldset>

          <p v-if="formError" class="error-note">{{ formError }}</p>

          <footer class="dialog-foot">
            <button type="button" class="btn-outline" @click="closeKpForm()">取消</button>
            <button
              type="button"
              class="btn-primary"
              data-test="kp-submit"
              :disabled="!selectedCourseId || submitting"
              @click="submitKnowledgePoint"
            >
              {{ submitting ? '提交中…' : editingPoint ? '保存标签' : '创建技能点' }}
            </button>
          </footer>
        </form>
      </section>
    </div>

    <!-- 新建课程：弹窗承载 spec B.7 五项字段 -->
    <div v-if="courseFormOpen" class="mask" @click.self="closeCourseForm()">
      <div class="dialog" role="dialog" aria-modal="true" aria-label="新建课程">
        <header class="dialog-head">
          <h3 class="dialog-title">新建课程</h3>
          <button
            type="button"
            class="btn-close"
            aria-label="关闭新建课程弹窗"
            @click="closeCourseForm()"
          >
            ×
          </button>
        </header>
        <p class="hint">字段与口径取 spec B.7；编码由后端生成，此处不填。</p>
        <div class="dialog-form-grid">
          <label class="field">
            课程名称
            <input v-model="courseForm.name" class="control" data-test="course-name" type="text" />
          </label>
          <label class="field">
            适用专业
            <input v-model="courseForm.major" class="control" data-test="course-major" type="text" />
          </label>
          <label class="field">
            学分
            <input
              v-model="courseForm.credit"
              class="control"
              data-test="course-credit"
              type="number"
              min="0.5"
              step="0.5"
            />
          </label>
          <label class="field">
            学时
            <input
              v-model="courseForm.hours"
              class="control"
              data-test="course-hours"
              type="number"
              min="1"
            />
          </label>
          <label class="field">
            状态
            <select v-model="courseForm.status" class="control" data-test="course-status">
              <option value="在用">在用</option>
              <option value="停开">停开</option>
              <option value="拟新增">拟新增</option>
            </select>
          </label>
        </div>
        <p v-if="courseError" class="error-note">{{ courseError }}</p>
        <footer class="dialog-foot">
          <button type="button" class="btn-outline" @click="closeCourseForm()">取消</button>
          <button
            type="button"
            class="btn-primary"
            data-test="course-submit"
            :disabled="courseSubmitting"
            @click="submitCourse"
          >
            {{ courseSubmitting ? '提交中…' : '创建课程' }}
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

.head {
  margin-bottom: var(--ti-space-4);
}

.title {
  margin: 0;
  font-size: var(--ti-font-xl);
}

.subtitle,
.hint,
.state-note,
.course-meta,
.kp-tags {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.card-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.sub-title {
  margin: 0 0 var(--ti-space-2);
  font-size: var(--ti-font-md);
}

.layout {
  display: grid;
  grid-template-columns: minmax(220px, 280px) 1fr;
  gap: var(--ti-space-4);
  align-items: start;
}

.pane {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
  min-width: 0;
}

.pane-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
  margin-bottom: var(--ti-space-3);
}

.pane-actions {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  flex: 0 0 auto;
}

.course-list,
.tree,
.nodes {
  list-style: none;
  margin: 0;
  padding: 0;
}

.course-list li {
  border-top: 1px solid var(--ti-color-border);
}

/* v4.96：每行是「课程按钮 + 删除」。课程按钮占据剩余宽度，删除贴着右边缘，
   避免长课名把删除按钮挤到第二行（那样每行高度不一致，看起来像列表坏了） */
.course-row {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
}

.btn-course {
  flex: 1 1 auto;
  min-width: 0;
}

.btn-course {
  display: flex;
  flex-direction: column;
  gap: var(--ti-space-1);
  width: 100%;
  padding: var(--ti-space-2) var(--ti-space-1);
  font: inherit;
  font-size: var(--ti-font-md);
  text-align: left;
  color: var(--ti-color-text);
  background: transparent;
  border: 0;
  cursor: pointer;
}

.btn-course[aria-pressed='true'] {
  color: var(--ti-color-primary);
  font-weight: 600;
}

.course-meta {
  margin: 0;
}

.group {
  border-top: 1px solid var(--ti-color-border);
  padding: var(--ti-space-2) 0;
}

.group-key {
  display: inline-block;
  font-size: var(--ti-font-sm);
  font-weight: 600;
  color: var(--ti-color-info-text);
  background: var(--ti-color-info-bg);
  border-radius: var(--ti-radius-sm);
  padding: 1px var(--ti-space-2);
}

.nodes {
  padding-left: var(--ti-space-4);
}

.node {
  padding: var(--ti-space-2) 0;
}

.node-head {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  flex-wrap: wrap;
}

.kp-code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.kp-name {
  font-size: var(--ti-font-md);
  font-weight: 600;
}

.kp-tags {
  margin: var(--ti-space-1) 0 0;
}

.badge {
  font-size: var(--ti-font-sm);
  border-radius: var(--ti-radius-sm);
  padding: 1px var(--ti-space-2);
}

.badge--unlinked {
  color: var(--ti-color-warning-text);
  background: var(--ti-color-warning-bg);
}

.badge--linked {
  color: var(--ti-color-success-text);
  background: var(--ti-color-success-bg);
}

/* 编辑态里编码 / 名称不是输入框：虚线边框 + 次级文字色，避免被当成「可以改但没反应」 */
.control--readonly {
  display: inline-block;
  background: var(--ti-color-bg-hover);
  color: var(--ti-color-text-secondary);
  border-style: dashed;
}

.tag-picker {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-2) var(--ti-space-3);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-elevated);
}

.tag-legend {
  padding: 0 var(--ti-space-1);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.tag-groups {
  display: flex;
  flex-direction: column;
  gap: var(--ti-space-2);
}

.tag-group {
  display: flex;
  align-items: baseline;
  gap: var(--ti-space-2);
  flex-wrap: wrap;
}

.tag-options {
  display: flex;
  flex-wrap: wrap;
  gap: var(--ti-space-2) var(--ti-space-3);
}

.tag-option {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-1);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text);
}

.form-row {
  display: flex;
  align-items: flex-end;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--ti-space-1);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

/* 按钮尺寸（高/内边距/字号/字重）由 content-pages.css 三类规格统一接管，这里只留配色 */
.control {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text);
  border-radius: var(--ti-radius-sm);
  border: 1px solid var(--ti-color-border-strong);
  background: var(--ti-color-bg-elevated);
  padding: var(--ti-space-2) var(--ti-space-3);
}

.btn-outline,
.btn-primary,
.btn-link {
  font: inherit;
  color: var(--ti-color-text);
  border-radius: var(--ti-radius-sm);
  border: 1px solid var(--ti-color-border-strong);
  background: var(--ti-color-bg-elevated);
}

.btn-outline {
  cursor: pointer;
}

.btn-outline:disabled {
  color: var(--ti-color-text-disabled);
  cursor: not-allowed;
}

.btn-primary {
  color: var(--ti-color-text-inverse);
  background: var(--ti-color-primary);
  border-color: var(--ti-color-primary);
  box-shadow: var(--ti-shadow-brand);
  cursor: pointer;
}

.btn-primary:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.btn-link {
  color: var(--ti-color-primary);
  border: 0;
  background: transparent;
  text-decoration: underline;
  cursor: pointer;
}

/* 破坏性操作单独一色：与「改标签」这种普通链接并排时，颜色是唯一能提示后果的信号 */
.btn-link--danger {
  color: var(--ti-color-danger-text);
  white-space: nowrap;
}

.btn-link:disabled {
  color: var(--ti-color-text-disabled);
  text-decoration: none;
  cursor: not-allowed;
}

.error-note {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-2) var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-danger-bg);
  color: var(--ti-color-danger-text);
  font-size: var(--ti-font-sm);
}

@media (max-width: 800px) {
  .layout {
    grid-template-columns: 1fr;
  }
}

/* ---- 弹窗：新建课程 / 新建技能点（含改标签）共用同一套弹层骨架 ---- */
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
  max-width: 560px;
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

.dialog-form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-4);
}

.dialog-form-grid .field:last-child {
  grid-column: 1 / -1;
}

.dialog-foot {
  display: flex;
  justify-content: flex-end;
  gap: var(--ti-space-2);
  margin-top: var(--ti-space-5);
}

.kp-form {
  min-width: 0;
}

@media (max-width: 560px) {
  .dialog {
    max-width: 92vw;
  }

  .dialog-form-grid {
    grid-template-columns: 1fr;
  }
}
</style>
