<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import {
  confirmTagMapping,
  createCourseTag,
  disableCourseTag,
  listCourseTags,
  listUnmappedTags,
  suggestTagMappings,
} from '@/api/governance'
import type { PageParams, PageResult } from '@/api/request'
import { useAsync } from '@/composables/useAsync'
import type {
  CourseTagVO,
  TagSuggestionVO,
  UnmappedTagVO,
} from '@/types/api.generated'

/**
 * 标签映射（tasks 6.7.3 / 6.7.5 / 6.7.6；SCN-04；REQ-15/16；AC-20/21/54/55；BI-10）。
 *
 * <p><b>原设计闭环（v4.89 补齐）：</b>① 先维护几个课程技能标签（新建 / 停用）；
 * ② 导入数据产生外部技能标签后，点「AI 辅助匹配」由 T-02 在课程标签全集内判语义；
 * ③ 模型判符合的给出建议与置信度，人工采纳或改选后逐条确认才算「打上标签」；
 * ④ 模型判无匹配 / 非技能词 / 需拆分的，留在待定队列，不硬塞一个目标。
 *
 * <p><b>建议 ≠ 映射。</b>`POST /tags/suggest` 只写 `map_suggested_*`，`mapped_to_id`
 * 只在人工 `POST /{id}/map` 时写（AC-55「未确认等同未映射」）。本页不臆造建议列表，
 * 也不把模型不可用渲染成「无匹配」——`reason` 必须原文展示（BI-09）。
 *
 * <p><b>逐条确认，不做批量。</b>后端只有 `POST /governance/tags/{id}/map`；
 * 不提供 `Promise.all` 循环出来的「批量采纳」。2026-12-09 用户裁决：
 * 后端没有的能力不在前端留登记说明，本页也不再展示端点缺失告示。
 *
 * <p><b>三态可区分</b>：未选目标且无建议 = 「待定」；有建议或已选但未确认 = 「已建议未确认」；
 * 确认成功 = 「已确认」。排序按引用频次降序、同频次按 id 升序（稳定，6.7.4）。
 *
 * <p><b>低置信度不默认选中</b>（ai-prompts §2.4）：confidence < 0.60 的建议只展示、
 * 不自动填进下拉，避免把「拿不准」伪装成「系统已认可」。
 */
const query = reactive<PageParams>({ page: 1, size: 20 })

const tagsAsync = useAsync<PageResult<UnmappedTagVO>, PageParams>((signal, params) =>
  listUnmappedTags(params ?? {}, signal),
)
const state = tagsAsync.state

// ---- 课程标签基线（外部新建的几个标签）----
const courseTags = ref<CourseTagVO[]>([])
const courseLoading = ref(true)
const courseError = ref('')
const baselineError = ref('')
const newName = ref('')
const newCategory = ref('技能')
const creating = ref(false)
const createOpen = ref(false)
const disablingId = ref('')

// ---- AI 辅助匹配（T-02）----
const suggestions = reactive<Record<string, TagSuggestionVO>>({})
const suggesting = ref(false)
const suggestError = ref('')
const suggestReason = ref('')
const suggestSummary = ref('')

// ---- 逐条确认 ----
const selection = reactive<Record<string, string>>({})
const confirmedIds = ref<Set<string>>(new Set())
const confirmingId = ref('')
const actionError = ref('')

const sortedTags = computed<UnmappedTagVO[]>(() =>
  [...(state.value.data?.list ?? [])].sort(
    (a, b) => b.postCount - a.postCount || a.id.localeCompare(b.id, 'zh-CN'),
  ),
)
const stateCounts = computed(() => {
  const counts = { unmapped: 0, draft: 0, confirmed: 0 }
  for (const tag of sortedTags.value) counts[tagState(tag)] += 1
  return counts
})

const total = computed(() => state.value.data?.total ?? '0')
const totalNumber = computed(() => Number(total.value) || 0)
const hasPrev = computed(() => query.page! > 1)
const hasNext = computed(() => query.page! * query.size! < totalNumber.value)

/** 后端已按 id 排序，这里只做保序分组，不二次排序（避免与服务端顺序漂移）。 */
const courseGroups = computed(() => {
  const groups = new Map<string, CourseTagVO[]>()
  for (const tag of courseTags.value) {
    const items = groups.get(tag.category) ?? []
    items.push(tag)
    groups.set(tag.category, items)
  }
  return Array.from(groups, ([category, items]) => ({ category, items }))
})

type TagState = 'unmapped' | 'draft' | 'confirmed'

const STATE_LABEL: Record<TagState, string> = {
  unmapped: '待定',
  draft: '已建议未确认',
  confirmed: '已确认',
}

function suggestedTargetId(tag: UnmappedTagVO): string {
  return suggestions[tag.id]?.targetTagId || tag.suggestedId || ''
}

function confidenceOf(tag: UnmappedTagVO): number | null {
  const live = suggestions[tag.id]
  if (live && live.confidence != null) return live.confidence
  return tag.suggestedScore ?? null
}

function liveReason(tag: UnmappedTagVO): string {
  return suggestions[tag.id]?.reason ?? ''
}

function hasSuggestion(tag: UnmappedTagVO): boolean {
  return !!suggestedTargetId(tag)
}

function tagState(tag: UnmappedTagVO): TagState {
  if (confirmedIds.value.has(tag.id)) return 'confirmed'
  if (selection[tag.id] || hasSuggestion(tag)) return 'draft'
  return 'unmapped'
}

function targetName(id: string): string {
  return courseTags.value.find((t) => t.id === id)?.name ?? `标签 #${id}`
}

function noMatchReason(tag: UnmappedTagVO): string {
  const live = suggestions[tag.id]
  if (live && !live.targetTagId) {
    return live.reason || '模型未给出可映射目标'
  }
  return '尚无 AI 建议；可先点「AI 辅助匹配」，或在下方人工指定一个课程标签'
}

/** 高置信建议才作默认值；低置信建议只展示，由人工明确选一次（ai-prompts §2.4）。 */
function defaultTarget(tag: UnmappedTagVO): string {
  const live = suggestions[tag.id]
  if (live?.targetTagId && !live.lowConfidence) return live.targetTagId
  const stored = tag.suggestedId
  if (stored && (tag.suggestedScore ?? 0) >= 0.6) return stored
  return ''
}

async function load(): Promise<void> {
  await tagsAsync.run({ ...query })
  for (const tag of sortedTags.value) {
    if (!selection[tag.id]) selection[tag.id] = defaultTarget(tag)
  }
}

async function loadCourseTags(): Promise<void> {
  courseLoading.value = true
  courseError.value = ''
  try {
    courseTags.value = await listCourseTags()
  } catch (err) {
    courseTags.value = []
    courseError.value = err instanceof Error ? err.message : '课程标签列表加载失败'
  } finally {
    courseLoading.value = false
  }
}

function closeCreate(): void {
  createOpen.value = false
  baselineError.value = ''
}

async function createTag(): Promise<void> {
  if (!newName.value.trim() || creating.value) return
  creating.value = true
  baselineError.value = ''
  try {
    const created = await createCourseTag({
      name: newName.value.trim(),
      category: newCategory.value,
    })
    courseTags.value = [...courseTags.value, created]
    newName.value = ''
    createOpen.value = false
  } catch (err) {
    baselineError.value = err instanceof Error ? err.message : '新建课程标签失败'
  } finally {
    creating.value = false
  }
}

async function disableTag(id: string): Promise<void> {
  if (disablingId.value) return
  disablingId.value = id
  baselineError.value = ''
  try {
    await disableCourseTag(id)
    courseTags.value = courseTags.value.filter((t) => t.id !== id)
    // 已选中该标签的条目清空选择：停用标签不能再作为确认目标
    for (const key of Object.keys(selection)) {
      if (selection[key] === id) selection[key] = ''
    }
  } catch (err) {
    baselineError.value = err instanceof Error ? err.message : '停用课程标签失败'
  } finally {
    disablingId.value = ''
    confirmDisableId.value = ''
  }
}

/**
 * 停用二次确认（v4.93，用户裁决）：× 只进入确认态，再点「确认停用」才真正调端点。
 * 停用虽不物理删除（历史映射保留），但会从 AI 候选与所有下拉里消失，误触代价不小。
 * 再次点 × 或点「取消」退出确认态；一次只有一条处于确认态。
 */
const confirmDisableId = ref('')

function askDisable(id: string): void {
  confirmDisableId.value = confirmDisableId.value === id ? '' : id
}

function cancelDisable(): void {
  confirmDisableId.value = ''
}

async function runSuggest(): Promise<void> {
  if (suggesting.value) return
  suggesting.value = true
  suggestError.value = ''
  suggestReason.value = ''
  suggestSummary.value = ''
  try {
    const batch = await suggestTagMappings()
    for (const key of Object.keys(suggestions)) delete suggestions[key]
    for (const item of batch.suggestions) suggestions[item.tagId] = item
    suggestReason.value = batch.reason ?? ''
    const matched = batch.suggestions.filter((s) => !!s.targetTagId).length
    suggestSummary.value = `本批返回 ${batch.suggestions.length} 条结论，其中 ${matched} 条给出可采纳目标`
    // 不刷新列表：刷新会丢掉只存在于本次响应里的 reason / decision
    for (const tag of sortedTags.value) {
      if (!selection[tag.id]) selection[tag.id] = defaultTarget(tag)
    }
  } catch (err) {
    suggestError.value = err instanceof Error ? err.message : 'AI 辅助匹配失败'
  } finally {
    suggesting.value = false
  }
}

async function confirmOne(tag: UnmappedTagVO): Promise<void> {
  const targetTagId = selection[tag.id]
  if (!targetTagId || confirmingId.value) return
  actionError.value = ''
  confirmingId.value = tag.id
  try {
    await confirmTagMapping(tag.id, { targetTagId })
    confirmedIds.value = new Set(confirmedIds.value).add(tag.id)
    await load()
  } catch (err) {
    actionError.value = err instanceof Error ? err.message : '确认映射失败'
  } finally {
    confirmingId.value = ''
  }
}

function goPage(delta: number): void {
  query.page = Math.max(1, (query.page ?? 1) + delta)
  void load()
}

onMounted(() => {
  void load()
  void loadCourseTags()
})
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">标签映射 <span class="count">待办 {{ total }}</span></h2>
      <p class="subtitle">
        先维护课程技能标签基线，再对导入产生的外部标签发起 AI 辅助匹配；模型判符合的给建议、
        人工逐条确认后才打标签，没匹配上的留在待定队列。确认不可覆盖（服务端 40901）。
      </p>
    </header>

    <!-- ① 课程标签基线：分组规整展示，新建收进弹窗 -->
    <section class="baseline">
      <header class="section-head">
        <h3 class="card-title">课程技能标签基线（{{ courseTags.length }}）</h3>
        <div class="section-actions">
          <button type="button" class="btn-primary" @click="createOpen = true">新建标签</button>
          <button type="button" class="btn-outline" @click="loadCourseTags()">刷新</button>
        </div>
      </header>
      <p class="hint">
        新建 / 停用按 spec 4.4 需专业负责人权限（超管可用）；无权限时服务端返回 40301，原文展示不吞错。
        停用后不再进入 AI 候选与下拉，已有映射的历史数据保留。
      </p>

      <p v-if="courseError" class="error-note" role="alert">
        课程标签加载失败：{{ courseError }}（此时不可确认）
        <button type="button" class="btn-link" @click="loadCourseTags()">重试</button>
      </p>
      <p v-else-if="courseLoading" class="state-note">正在加载课程标签…</p>
      <p v-else-if="courseTags.length === 0" class="hint">
        基线为空：AI 没有可选目标，请先新建几个课程技能标签。
      </p>
      <ul v-else class="baseline-list">
        <li v-for="group in courseGroups" :key="group.category" class="baseline-group">
          <span class="group-label">
            {{ group.category }}
            <span class="group-count">{{ group.items.length }}</span>
          </span>
          <span class="group-chips">
            <span
              v-for="tag in group.items"
              :key="tag.id"
              class="chip"
              :class="{ 'chip--confirming': confirmDisableId === tag.id }"
              :data-id="tag.id"
            >
              <span class="chip-name">{{ tag.name }}</span>
              <template v-if="confirmDisableId === tag.id">
                <button
                  type="button"
                  class="chip-confirm"
                  :disabled="disablingId === tag.id"
                  @click="disableTag(tag.id)"
                >
                  确认停用
                </button>
                <button type="button" class="chip-cancel" @click="cancelDisable">取消</button>
              </template>
              <button
                v-else
                type="button"
                class="chip-remove"
                :disabled="disablingId === tag.id"
                :aria-label="`停用 ${tag.name}`"
                @click="askDisable(tag.id)"
              >
                ×
              </button>
            </span>
          </span>
        </li>
      </ul>
    </section>

    <!-- ②③ 未映射外部标签：AI 入口 + 建议 / 待定 / 逐条确认 -->
    <section class="list">
      <header class="section-head">
        <h3 class="card-title">未映射外部标签</h3>
        <div class="section-actions">
          <!-- AI 辅助匹配入口：放在待办列表区，紧贴需要它处理的数据 -->
          <button
            type="button"
            class="btn-primary"
            :disabled="suggesting || courseTags.length === 0"
            :title="courseTags.length === 0 ? '课程标签基线为空，AI 没有可判语义的目标' : '对本页待办批量发起 AI 语义匹配'"
            @click="runSuggest()"
          >
            {{ suggesting ? '匹配中…' : 'AI 辅助匹配' }}
          </button>
          <button type="button" class="btn-outline" @click="load()">刷新列表</button>
        </div>
      </header>
      <p class="hint">
        「AI 辅助匹配」在启用中的课程标签全集内判语义：只给建议与置信度，不自动打标；
        置信度 &lt; 0.60 的只展示、不默认选中。人工逐条确认后才算打上标签。
      </p>
      <p v-if="suggestError" class="error-note" role="alert">{{ suggestError }}</p>
      <p v-if="suggestReason" class="error-note" role="status">
        模型未给出结论：{{ suggestReason }}（这不是「无匹配」，请稍后重试或人工指定）
      </p>
      <p v-if="suggestSummary" class="state-note">{{ suggestSummary }}</p>
      <p v-else-if="!suggesting" class="state-note">尚未发起本轮匹配：点右上角「AI 辅助匹配」批量生成建议。</p>

      <!-- 三态统计：一眼看清这批待办走到了哪一步 -->
      <div v-if="sortedTags.length > 0" class="state-strip">
        <span class="stat-chip stat-chip--unmapped">待定 {{ stateCounts.unmapped }}</span>
        <span class="stat-chip stat-chip--draft">已建议未确认 {{ stateCounts.draft }}</span>
        <span class="stat-chip stat-chip--confirmed">已确认 {{ stateCounts.confirmed }}</span>
      </div>

      <p v-if="state.error" class="error-note">
        标签加载失败：{{ state.error }}
        <button type="button" class="btn-link" @click="load()">重试</button>
      </p>
      <p v-else-if="state.loading" class="state-note">正在加载…</p>
      <p v-else-if="sortedTags.length === 0" class="state-note">无符合条件数据</p>
      <ul v-else class="rows">
        <li v-for="tag in sortedTags" :key="tag.id" class="row" :data-id="tag.id">
          <div class="row-main">
            <div class="row-head">
              <span class="tag-name">{{ tag.name }}</span>
              <span class="badge" :class="`badge--${tagState(tag)}`">
                {{ STATE_LABEL[tagState(tag)] }}
              </span>
            </div>
            <p class="tag-meta">{{ tag.category || '未分类' }}，引用 {{ tag.postCount }}</p>

            <div v-if="hasSuggestion(tag)" class="suggestion">
              <p class="suggestion-line">
                AI 建议：<strong>{{ targetName(suggestedTargetId(tag)) }}</strong>
                <span v-if="confidenceOf(tag) !== null">，置信度 {{ confidenceOf(tag) }}</span>
                <span v-if="suggestions[tag.id]?.lowConfidence" class="low">（低置信度，未默认选中）</span>
              </p>
              <p class="hint">
                {{ liveReason(tag) || '已落库的历史建议，本次未重算' }}
              </p>
            </div>
            <p v-else class="hint hint--pending">待定：{{ noMatchReason(tag) }}</p>

            <p v-if="tagState(tag) === 'draft'" class="hint">
              已选目标但尚未确认，当前仍是未落库状态（BI-10：未确认等同未映射）。
            </p>
          </div>

          <div class="row-actions">
            <label class="field">
              目标课程标签（必选）
              <select
                v-model="selection[tag.id]"
                class="control"
                :aria-label="`目标课程标签 ${tag.id}`"
              >
                <option value="">请选择课程标签</option>
                <optgroup
                  v-for="group in courseGroups"
                  :key="group.category"
                  :label="group.category"
                >
                  <option v-for="c in group.items" :key="c.id" :value="c.id">{{ c.name }}</option>
                </optgroup>
              </select>
            </label>
            <button
              type="button"
              class="btn-confirm"
              :disabled="
                !selection[tag.id] ||
                confirmingId === tag.id ||
                tagState(tag) === 'confirmed' ||
                !!courseError ||
                courseTags.length === 0
              "
              @click="confirmOne(tag)"
            >
              确认映射
            </button>
          </div>
        </li>
      </ul>

      <div v-if="sortedTags.length > 0" class="pager">
        <button type="button" class="btn-outline" :disabled="!hasPrev" @click="goPage(-1)">上一页</button>
        <span>第 {{ query.page }} 页</span>
        <button type="button" class="btn-outline" :disabled="!hasNext" @click="goPage(1)">下一页</button>
      </div>
      <p v-if="actionError" class="error-note">{{ actionError }}</p>
    </section>

    <!-- 新建课程技能标签：弹窗承载，入口收敛到基线面板右上角的主按钮 -->
    <div v-if="createOpen" class="mask" @click.self="closeCreate()">
      <div class="dialog" role="dialog" aria-modal="true" aria-label="新建课程技能标签">
        <header class="dialog-head">
          <h3 class="dialog-title">新建课程技能标签</h3>
          <button type="button" class="btn-close" aria-label="关闭新建标签弹窗" @click="closeCreate()">
            ×
          </button>
        </header>
        <p class="hint">
          新建后立即进入 AI 匹配候选与下拉选项；同名标签会被服务端 40901 拒绝并原文提示。
        </p>
        <div class="dialog-form">
          <label class="field">
            标签名
            <input
              v-model="newName"
              class="control"
              type="text"
              placeholder="如：Spring Boot"
              aria-label="新建课程标签名称"
            />
          </label>
          <label class="field">
            分类维度
            <select v-model="newCategory" class="control" aria-label="新建课程标签分类维度">
              <option value="技能">技能</option>
              <option value="工具">工具</option>
              <option value="工程能力">工程能力</option>
            </select>
          </label>
        </div>
        <p v-if="baselineError" class="error-note" role="alert">{{ baselineError }}</p>
        <footer class="dialog-foot">
          <button type="button" class="btn-outline" @click="closeCreate()">取消</button>
          <button
            type="button"
            class="btn-primary"
            :disabled="!newName.trim() || creating"
            @click="createTag()"
          >
            {{ creating ? '创建中…' : '创建' }}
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
.baseline,
.list {
  margin-bottom: var(--ti-space-4);
}

.title {
  margin: 0;
  font-size: var(--ti-font-xl);
}

.count {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-warning-text);
  background: var(--ti-color-warning-bg);
  border-radius: var(--ti-radius-sm);
  padding: 1px var(--ti-space-2);
  vertical-align: middle;
}

.subtitle,
.hint,
.state-note,
.tag-meta {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.card-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.section-head,
.list-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ti-space-3);
  margin-bottom: var(--ti-space-3);
}

.section-actions {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  flex: 0 0 auto;
}

.baseline,
.list {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-5);
}

/*
 * 基线标签：分类列固定宽 + 标签统一尺寸的分组行，不再一整片平铺。
 * 停用动作收进 chip 内的紧凑图标按钮（aria-label 保留完整语义），常态弱化、悬停显红。
 */
.baseline-list {
  list-style: none;
  margin: var(--ti-space-3) 0 0;
  padding: 0;
  border-top: 1px solid var(--ti-color-border);
}

.baseline-group {
  display: grid;
  grid-template-columns: 5em minmax(0, 1fr);
  align-items: start;
  gap: var(--ti-space-3);
  padding: var(--ti-space-3) 0;
  border-bottom: 1px solid var(--ti-color-border);
}

.group-label {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-2);
  font-size: var(--ti-font-sm);
  font-weight: 600;
  color: var(--ti-color-text-secondary);
  padding-top: 2px;
}

/* 分组计数徽标：不用逐个数 chip 就知道每组规模，与标题总数呼应 */
.group-count {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 20px;
  height: 18px;
  padding: 0 6px;
  border-radius: 9px;
  background: var(--ti-color-bg-hover);
  color: var(--ti-color-text-secondary);
  font-size: var(--ti-font-xs);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.group-chips {
  display: flex;
  flex-wrap: wrap;
  gap: var(--ti-space-2);
}

.chip {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-1);
  height: 26px;
  padding: 0 4px 0 var(--ti-space-2);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-subtle);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text);
  white-space: nowrap;
}

.chip-name {
  overflow: hidden;
  text-overflow: ellipsis;
}

.chip-remove {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 18px;
  height: 18px;
  flex: 0 0 18px;
  border: 0;
  border-radius: var(--ti-radius-sm);
  background: transparent;
  color: var(--ti-color-text-disabled);
  font-size: 14px;
  line-height: 1;
  cursor: pointer;
  transition: color var(--ti-motion-fast) ease, background var(--ti-motion-fast) ease;
}

.chip-remove:hover:not(:disabled) {
  color: var(--ti-color-danger-text);
  background: var(--ti-color-danger-bg);
}

/* 二次确认态：chip 变警示色，× 展开为「确认停用 / 取消」两个动作 */
.chip--confirming {
  border-color: var(--ti-color-danger-text);
  background: var(--ti-color-danger-bg);
}

.chip-confirm,
.chip-cancel {
  font: inherit;
  font-size: var(--ti-font-xs);
  border: 0;
  background: transparent;
  padding: 0;
  cursor: pointer;
  white-space: nowrap;
}

.chip-confirm {
  color: var(--ti-color-danger-text);
  font-weight: 600;
  text-decoration: underline;
}

.chip-confirm:disabled {
  color: var(--ti-color-text-disabled);
  cursor: not-allowed;
  text-decoration: none;
}

.chip-cancel {
  color: var(--ti-color-text-secondary);
}

.chip-cancel:hover {
  color: var(--ti-color-text);
}

.chip-remove:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

/*
 * 待办行：双栏网格——左栏是待办内容（名称 / 徽标 / 建议块），
 * 右栏是固定宽的操作区（下拉 + 确认按钮纵向排布）。
 * 每行的「看」与「做」各占一列，不再全部纵向堆成一摞。
 */
.rows {
  list-style: none;
  margin: var(--ti-space-3) 0 0;
  padding: 0;
  border-top: 1px solid var(--ti-color-border);
}

.row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 300px;
  gap: var(--ti-space-3) var(--ti-space-5);
  align-items: start;
  padding: var(--ti-space-4) var(--ti-space-2);
  border-bottom: 1px solid var(--ti-color-border);
  border-radius: 0;
  transition: background var(--ti-motion-fast) ease;
}

.row:hover {
  background: var(--ti-color-bg-subtle);
}

.row-main {
  min-width: 0;
}

.row-head {
  display: flex;
  align-items: center;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.tag-name {
  font-size: var(--ti-font-md);
  font-weight: 600;
}

.tag-meta {
  margin: var(--ti-space-1) 0 0;
}

/*
 * 建议块与待定块：同为「结论区」，用左侧强调线区分性质——
 * 建议（有结论）实线墨蓝，待定（没有结论）虚线中性灰。
 */
.suggestion {
  margin-top: var(--ti-space-2);
  padding: var(--ti-space-2) var(--ti-space-3);
  border-left: 2px solid var(--ti-color-primary);
  border-radius: 0 var(--ti-radius-sm) var(--ti-radius-sm) 0;
  background: var(--ti-color-info-bg);
}

.hint--pending {
  margin-top: var(--ti-space-2);
  padding: var(--ti-space-2) var(--ti-space-3);
  border-left: 2px dashed var(--ti-color-border-strong);
  background: var(--ti-color-bg-subtle);
}

/* 右栏操作区：纵向排布，下拉与确认按钮同宽，整列贴齐右缘 */
.row-actions {
  display: flex;
  flex-direction: column;
  gap: var(--ti-space-2);
}

.row-actions .control {
  width: 100%;
}

.row-actions .btn-confirm {
  width: 100%;
}

/* 三态统计条：数字与徽标同源同色，扫一眼就知道这批待办的进度构成 */
.state-strip {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  flex-wrap: wrap;
  margin-top: var(--ti-space-3);
}

.stat-chip {
  display: inline-flex;
  align-items: center;
  height: 24px;
  padding: 0 var(--ti-space-3);
  border-radius: 999px;
  font-size: var(--ti-font-sm);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.stat-chip--unmapped {
  color: var(--ti-color-warning-text);
  background: var(--ti-color-warning-bg);
}

.stat-chip--draft {
  color: var(--ti-color-info-text);
  background: var(--ti-color-info-bg);
}

.stat-chip--confirmed {
  color: var(--ti-color-success-text);
  background: var(--ti-color-success-bg);
}

.suggestion-line {
  margin: 0;
  font-size: var(--ti-font-sm);
}

.low {
  color: var(--ti-color-warning-text);
}

/* 三态双通道：文案 + 浅底徽标，不只靠颜色 */
.badge {
  font-size: var(--ti-font-sm);
  border-radius: var(--ti-radius-sm);
  padding: 1px var(--ti-space-2);
}

.badge--unmapped {
  color: var(--ti-color-warning-text);
  background: var(--ti-color-warning-bg);
}

.badge--draft {
  color: var(--ti-color-info-text);
  background: var(--ti-color-info-bg);
}

.badge--confirmed {
  color: var(--ti-color-success-text);
  background: var(--ti-color-success-bg);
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
.btn-confirm,
.btn-primary,
.btn-link {
  font: inherit;
  color: var(--ti-color-text);
  border-radius: var(--ti-radius-sm);
  border: 1px solid var(--ti-color-border-strong);
  background: var(--ti-color-bg-elevated);
}

/* 主操作：实心主色，从一排线框按钮里托出来 */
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

.btn-confirm {
  color: var(--ti-color-primary);
  cursor: pointer;
}

.btn-confirm:disabled,
.btn-outline:disabled,
.btn-link:disabled {
  color: var(--ti-color-text-disabled);
  border-color: var(--ti-color-border);
  cursor: not-allowed;
}.btn-outline {
  cursor: pointer;
}

.btn-link {
  color: var(--ti-color-primary);
  border: 0;
  background: transparent;
  text-decoration: underline;
  cursor: pointer;
}

.pager {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-3);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.error-note {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-2) var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-danger-bg);
  color: var(--ti-color-danger-text);
  font-size: var(--ti-font-sm);
}

/* ---- 新建标签弹窗：与全站弹层同源（mask + 面板 + 头/体/脚） ---- */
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
  max-width: 460px;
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
  border: 0;
  border-radius: var(--ti-radius-sm);
  background: transparent;
  color: var(--ti-color-text-disabled);
  font-size: 16px;
  cursor: pointer;
}

.btn-close:hover {
  color: var(--ti-color-text);
  background: var(--ti-color-bg-hover);
}

.dialog-form {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 140px;
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-4);
}

.dialog-foot {
  display: flex;
  justify-content: flex-end;
  gap: var(--ti-space-2);
  margin-top: var(--ti-space-5);
}

/* 窄屏：双栏行折回单栏，操作区回到横向排布；面板内边距同步收紧 */
@media (max-width: 860px) {
  .row {
    grid-template-columns: 1fr;
    gap: var(--ti-space-3);
  }

  .row-actions {
    flex-direction: row;
    align-items: flex-end;
    flex-wrap: wrap;
  }

  .row-actions .field {
    flex: 1 1 220px;
  }

  .row-actions .control,
  .row-actions .btn-confirm {
    width: auto;
  }

  .baseline,
  .list {
    padding: var(--ti-space-4);
  }
}
</style>
