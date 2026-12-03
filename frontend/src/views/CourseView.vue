<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import {
  createKnowledgePoint,
  listCourses,
  listKnowledgePoints,
} from '@/api/resource'
import type { PageParams } from '@/api/request'
import { useAsync } from '@/composables/useAsync'
import type { CoursePageVO, KnowledgePointVO } from '@/types/api.generated'

/**
 * 课程与知识技能点（tasks 6.9.2 / SCN-06 / REQ-23 / AC-29、AC-59 / D-32）。
 *
 * <p><b>左侧课程树 / 右侧知识点树</b>：课程选中后才按 `courseId` 取技能点
 * （`GET /resource/knowledge-points` 的 courseId 是必填参数），不预取全部课程的点。
 * 知识点按编码前缀分组成两级树，标签对应关系逐条可见，支持一次挂多个标签。
 *
 * <p><b>未关联标签必须单独标出</b>：`tagCount=0` / `tagIds` 为空 / `tagState`
 * 标记为未关联时，显示「未关联标签」徽标，并说明它不计入覆盖率分母（AC-59、
 * D-32），不能混在已关联列表里让它看起来像「已覆盖」。
 *
 * <p>登记偏差：课程修改端点本期只能改状态（P-64），本页不提供改名/学分/学时编辑；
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
const form = reactive({ code: '', name: '', tagIdsText: '' })
const formError = ref('')
const submitting = ref(false)

function selectCourse(id: string): void {
  selectedCourseId.value = id
  void kps.run(id)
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

function isUnlinked(kp: KnowledgePointVO): boolean {
  return (
    kp.tagCount === 0 ||
    kp.tagIds.length === 0 ||
    /(未关联|UNLINKED|NONE)/i.test(kp.tagState ?? '')
  )
}

async function submitKnowledgePoint(): Promise<void> {
  formError.value = ''
  if (!selectedCourseId.value || !form.code.trim() || !form.name.trim()) {
    formError.value = '请先选择课程，并填写技能点编码与名称'
    return
  }
  const tagIds = form.tagIdsText
    .split(/[,，\s]+/)
    .map((value) => value.trim())
    .filter(Boolean)
  submitting.value = true
  try {
    await createKnowledgePoint({
      courseId: selectedCourseId.value,
      code: form.code.trim(),
      name: form.name.trim(),
      tagIds,
    })
    form.code = ''
    form.name = ''
    form.tagIdsText = ''
    await kps.run(selectedCourseId.value)
  } catch (err) {
    formError.value = err instanceof Error ? err.message : '新增技能点失败'
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  void courses.run({ page: 1, size: 100 })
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
        <h3 class="card-title">课程（{{ coursesState.data?.total ?? '0' }}）</h3>
        <p v-if="coursesState.error" class="error-note">
          {{ coursesState.error }}
          <button type="button" class="btn-link" @click="courses.run({ page: 1, size: 100 })">重试</button>
        </p>
        <p v-else-if="coursesState.loading" class="state-note">正在加载…</p>
        <p v-else-if="(coursesState.data?.list ?? []).length === 0" class="state-note">无符合条件数据</p>
        <ul v-else class="course-list">
          <li v-for="course in coursesState.data?.list ?? []" :key="course.id">
            <button
              type="button"
              class="btn-course"
              :aria-pressed="selectedCourseId === course.id"
              @click="selectCourse(course.id)"
            >
              {{ course.name }}
              <span class="course-meta">{{ course.major || '未设专业' }} · {{ course.status }}</span>
            </button>
          </li>
        </ul>
      </section>

      <section class="pane" aria-label="知识技能点树">
        <header class="pane-head">
          <h3 class="card-title">{{ selectedCourseName }} · 知识技能点</h3>
          <button
            type="button"
            class="btn-outline"
            :disabled="!selectedCourseId"
            @click="kps.run(selectedCourseId)"
          >
            刷新技能点
          </button>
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
                </div>
                <p class="kp-tags">
                  标签：{{ kp.tagIds.length > 0 ? kp.tagIds.join('、') : '无' }}
                  <template v-if="isUnlinked(kp)"> · 不计入覆盖率分母（D-32）</template>
                </p>
              </li>
            </ul>
          </li>
        </ul>

        <form class="kp-form" @submit.prevent="submitKnowledgePoint">
          <h4 class="sub-title">新增技能点（可挂多标签）</h4>
          <div class="form-row">
            <label class="field">
              编码
              <input v-model="form.code" class="control" type="text" placeholder="KP-GE-01" />
            </label>
            <label class="field">
              名称
              <input v-model="form.name" class="control" type="text" placeholder="需求分析" />
            </label>
            <label class="field">
              标签 id（逗号分隔）
              <input v-model="form.tagIdsText" class="control" type="text" placeholder="101,102" />
            </label>
            <button type="submit" class="btn-primary" :disabled="!selectedCourseId || submitting">
              新增
            </button>
          </div>
          <p v-if="formError" class="error-note">{{ formError }}</p>
        </form>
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

.kp-form {
  margin-top: var(--ti-space-5);
  padding: var(--ti-space-3);
  background: var(--ti-color-bg-hover);
  border-radius: var(--ti-radius-sm);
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

.btn-outline {
  cursor: pointer;
}

.btn-outline:disabled,
.btn-primary:disabled {
  color: var(--ti-color-text-disabled);
  cursor: not-allowed;
}

.btn-primary {
  color: var(--ti-color-text-inverse);
  background: var(--ti-color-primary);
  border-color: var(--ti-color-primary);
  cursor: pointer;
}

.btn-link {
  color: var(--ti-color-primary);
  border: 0;
  background: transparent;
  padding: 0 var(--ti-space-1);
  text-decoration: underline;
  cursor: pointer;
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
</style>
