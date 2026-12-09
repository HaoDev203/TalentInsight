<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import {
  confirmNormalize,
  listPendingTitles,
  listStandardPositions,
  type PendingTitleParams,
} from '@/api/governance'
import type { PageResult } from '@/api/request'
import { useAsync } from '@/composables/useAsync'
import type { PendingTitleVO, StandardPositionVO } from '@/types/api.generated'

/**
 * 待归一区（tasks 6.7.2 / 4.3.7 / SCN-02 / REQ-05 / AC-06，D-11）。
 *
 * <p><b>不做批量确认。</b>后端只有逐条
 * `POST /governance/job-titles/{id}/normalize`，`api/governance.ts` 也只导出
 * `confirmNormalize`。用 `Promise.all` 循环 N 次逐条端点，产生的是 N 个独立事务、
 * N 条独立留痕，失败时还会留下一半已确认的数据——它长得像「一次批量」，实际不是。
 * 2026-12-09 用户裁决：后端没有的能力不在前端留登记说明，本页不提供批量入口。
 *
 * <p><b>建议与理由都来自 VO 原文</b>：`PendingTitleVO.suggestions[].reason`
 * 与队列级 `suggestionReason` 直接渲染，不在前端臆造命中依据（D-11）。
 *
 * <p><b>未确认项只标「待确认」</b>。队列本身就是 `std_position_id` 为空的记录，
 * 后端 VO 里也没有「归一状态」字段；把未确认项写成「已归一」会让用户以为
 * 这条已经进标准岗位库。确认成功后才标「已确认」，并刷新队列。
 *
 * <p><b>每条都必须有一个可选的岗位下拉（v4.88）。</b>此前只有「建议」这一个触点：
 * 建议为空时页面不渲染任何选项，`selection` 永远为空、按钮永远禁用——28 条待归一
 * 因此一条也确认不了，而界面还在说「请先在标准岗位库定位」，那个库并不存在页面。
 * 建议只是**默认值**，不是唯一选项：系统给不准或给不出时，人工照样要能归（D-11）。
 * 下拉的另一半是数据：`GET /governance/std-positions` 返回启用中的岗位全集，
 * 按 `category` 分组；该请求失败或返回空集都必须显式暴露，并禁止确认——
 * 静默给一个只有「请选择」的空下拉，会被读成「库里没有岗位」而不是「没取到」。
 */
/** 每页条数可选档位：队列条目卡片较高，10 条一屏才不至于滚很久。 */
const SIZE_OPTIONS = [10, 20, 50]

const query = reactive<PendingTitleParams>({ page: 1, size: 10, keyword: '' })

const queue = useAsync<PageResult<PendingTitleVO>, PendingTitleParams>((signal, params) =>
  listPendingTitles(params ?? {}, signal),
)
const state = queue.state

const selection = reactive<Record<string, string>>({})
const notes = reactive<Record<string, string>>({})
const confirmedIds = ref<Set<string>>(new Set())
const confirmingId = ref('')

/**
 * 归一弹窗（v4.93 用户裁决）：卡片上只留一个入口按钮，标准岗位选择、备注、
 * 确认动作全部收进弹层——此前每张卡片平铺一个原生下拉 + 输入框 + 按钮，
 * 33 条队列滚下去满屏裸露控件。
 *
 * <p><b>弹窗内用局部状态</b>：`dialogSelection/dialogNote` 只在点「确认归一」时
 * 写回全局 `selection/notes`；取消即丢弃，不留半选状态。
 */
const dialogItem = ref<PendingTitleVO | null>(null)
const dialogSelection = ref('')
const dialogNote = ref('')
const dialogError = ref('')

// 下拉数据源：启用中的标准岗位全集。初始 loading=true，避免首帧闪一下「库为空」。
const positions = ref<StandardPositionVO[]>([])
const positionsLoading = ref(true)
const positionsError = ref('')

const rows = computed<PendingTitleVO[]>(() => state.value.data?.list ?? [])
const total = computed(() => state.value.data?.total ?? '0')
const totalNumber = computed(() => Number(total.value) || 0)
const totalPages = computed(() => Math.max(1, Math.ceil(totalNumber.value / (query.size ?? 10))))
const hasPrev = computed(() => query.page! > 1)
const hasNext = computed(() => query.page! * query.size! < totalNumber.value)

/** 后端已按分类排序，这里只做保序分组，不二次排序（避免与服务端顺序漂移）。 */
const positionGroups = computed(() => {
  const groups = new Map<string, StandardPositionVO[]>()
  for (const position of positions.value) {
    const items = groups.get(position.category) ?? []
    items.push(position)
    groups.set(position.category, items)
  }
  return Array.from(groups, ([category, items]) => ({ category, items }))
})

async function loadPositions(): Promise<void> {
  positionsLoading.value = true
  positionsError.value = ''
  try {
    positions.value = await listStandardPositions()
  } catch (err) {
    positions.value = []
    positionsError.value = err instanceof Error ? err.message : '标准岗位列表加载失败'
  } finally {
    positionsLoading.value = false
  }
}

async function load(): Promise<void> {
  await queue.run({ ...query })
  // 默认选中每条的首个建议：既避免「没选就确认」，也让键盘用户不必先逐个点选
  for (const item of rows.value) {
    if (!selection[item.id] && item.suggestions.length > 0) {
      selection[item.id] = item.suggestions[0].stdPositionId
    }
  }
}

/** 卡片上的「拟归一」摘要：显示当前选中岗位名（建议里或岗位全集里都能查到）。 */
function selectionName(id: string): string {
  const stdId = selection[id]
  if (!stdId) return ''
  const fromPositions = positions.value.find((p) => p.id === stdId)
  if (fromPositions) return fromPositions.name
  const fromSuggestion = rows.value
    .find((row) => row.id === id)
    ?.suggestions.find((s) => s.stdPositionId === stdId)
  return fromSuggestion?.positionName ?? ''
}

function openDialog(item: PendingTitleVO): void {
  dialogItem.value = item
  dialogSelection.value = selection[item.id] ?? ''
  dialogNote.value = notes[item.id] ?? ''
  dialogError.value = ''
}

function closeDialog(): void {
  dialogItem.value = null
}

/** 弹窗内的确认：成功才写回选择与备注、关弹窗、刷新队列；失败把原因留在弹窗内。 */
async function confirmFromDialog(): Promise<void> {
  const item = dialogItem.value
  if (!item || !dialogSelection.value || confirmingId.value) return
  dialogError.value = ''
  confirmingId.value = item.id
  try {
    await confirmNormalize(item.id, {
      stdPositionId: dialogSelection.value,
      note: dialogNote.value ?? '',
    })
    confirmedIds.value = new Set(confirmedIds.value).add(item.id)
    selection[item.id] = dialogSelection.value
    notes[item.id] = dialogNote.value ?? ''
    dialogItem.value = null
    // 只刷新当前队列，不重置关键词/页码；后端 pending 队列不再返回已归一的记录
    await load()
  } catch (err) {
    dialogError.value = err instanceof Error ? err.message : '确认失败'
  } finally {
    confirmingId.value = ''
  }
}

function onFilterChange(): void {
  query.page = 1
  void load()
}

/** 换每页条数：当前页码在新分母下可能越界，回到第 1 页语义最干净。 */
function onSizeChange(): void {
  query.page = 1
  void load()
}

function goPage(delta: number): void {
  query.page = Math.max(1, (query.page ?? 1) + delta)
  void load()
}

onMounted(() => {
  void load()
  void loadPositions()
})
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">待归一区</h2>
      <p class="subtitle">
        归一建议按命中依据随队列返回；建议只是默认值，可在「标准岗位」下拉里改选或人工指定。
        确认走逐条端点，重复确认由服务端返回 40901。
      </p>
    </header>

    <section class="queue">
      <header class="queue-head">
        <h3 class="card-title">待归一队列（{{ total }} 条）</h3>
        <label class="filter">
          关键词
          <input
            v-model="query.keyword"
            class="control"
            type="text"
            placeholder="按原名筛选"
            @change="onFilterChange"
          />
        </label>
        <button type="button" class="btn-outline" @click="load()">刷新队列</button>
      </header>

      <!-- 下拉数据源的三态：失败 / 空库 / 正常。失败与空库都禁止确认（不吞错）。 -->
      <p v-if="positionsError" class="error-note" role="alert">
        标准岗位下拉加载失败：{{ positionsError }}（此时不可确认）
        <button type="button" class="btn-link btn-position-retry" @click="loadPositions()">重试</button>
      </p>
      <p v-else-if="!positionsLoading && positions.length === 0" class="hint">
        标准岗位库当前无启用岗位，无法归一；请先在标准岗位库维护数据。
      </p>

      <p v-if="state.error" class="error-note">
        队列加载失败：{{ state.error }}
        <button type="button" class="btn-link" @click="load()">重试</button>
      </p>
      <p v-else-if="state.loading" class="state-note">正在加载…</p>
      <p v-else-if="rows.length === 0" class="state-note">无符合条件数据</p>
      <ul v-else class="rows">
        <li v-for="item in rows" :key="item.id" class="row" :data-id="item.id">
          <div class="row-head">
            <span class="raw-name">{{ item.rawName }}</span>
            <span class="badge" :class="confirmedIds.has(item.id) ? 'badge--done' : 'badge--pending'">
              {{ confirmedIds.has(item.id) ? '已确认' : '待确认' }}
            </span>
          </div>
          <p class="queue-reason">队列依据：{{ item.suggestionReason || '未提供' }}</p>

          <fieldset class="suggestions">
            <legend>归一建议与命中依据</legend>
            <p v-for="s in item.suggestions" :key="s.stdPositionId" class="suggestion">
              <span class="s-name">{{ s.positionName }}</span>
              <span class="s-score">匹配 {{ s.score }}</span>
              <span class="s-reason">理由：{{ s.reason }}</span>
            </p>
            <p class="hint">建议只是默认值，可在「选择岗位并归一」弹层里改选任意启用岗位。</p>
            <p v-if="item.suggestions.length === 0" class="hint">
              该条无建议（三级均未命中），请在弹层中的「标准岗位」下拉人工指定。
            </p>
          </fieldset>

          <div class="row-actions">
            <button
              type="button"
              class="btn-open-dialog"
              :disabled="!!positionsError || positions.length === 0"
              @click="openDialog(item)"
            >
              选择岗位并归一
            </button>
            <span v-if="selection[item.id]" class="picked-name">
              拟归一：{{ selectionName(item.id) }}
            </span>
          </div>
        </li>
      </ul>

      <div v-if="rows.length > 0" class="pager">
        <label class="pager-size">
          每页
          <select
            v-model.number="query.size"
            class="control pager-size-select"
            aria-label="每页条数"
            @change="onSizeChange"
          >
            <option v-for="n in SIZE_OPTIONS" :key="n" :value="n">{{ n }} 条</option>
          </select>
        </label>
        <button type="button" class="btn-outline" :disabled="!hasPrev" @click="goPage(-1)">
          上一页
        </button>
        <span class="pager-info">第 {{ query.page }} / {{ totalPages }} 页 · 共 {{ total }} 条</span>
        <button type="button" class="btn-outline" :disabled="!hasNext" @click="goPage(1)">
          下一页
        </button>
      </div>
    </section>

    <!-- 归一弹层：标准岗位选择 / 备注 / 确认全部在这里完成（骨架与 ManualEntryDialog 一致） -->
    <div v-if="dialogItem" class="mask" @click.self="closeDialog">
      <div
        class="dialog"
        role="dialog"
        aria-modal="true"
        :aria-label="`归一 ${dialogItem.rawName}`"
      >
        <header class="dialog-head">
          <h3 class="dialog-title">归一「{{ dialogItem.rawName }}」</h3>
          <button type="button" class="btn-close" @click="closeDialog">关闭</button>
        </header>
        <p class="dialog-note">队列依据：{{ dialogItem.suggestionReason || '未提供' }}</p>

        <fieldset v-if="dialogItem.suggestions.length > 0" class="suggestions">
          <legend>归一建议与命中依据（点选即采用）</legend>
          <label
            v-for="s in dialogItem.suggestions"
            :key="s.stdPositionId"
            class="suggestion"
          >
            <input
              v-model="dialogSelection"
              type="radio"
              :name="`normalize-${dialogItem.id}`"
              :value="s.stdPositionId"
            />
            <span class="s-name">{{ s.positionName }}</span>
            <span class="s-score">匹配 {{ s.score }}</span>
            <span class="s-reason">理由：{{ s.reason }}</span>
          </label>
          <p class="hint">建议只是默认值，可在下方「标准岗位」下拉里改选任意启用岗位。</p>
        </fieldset>
        <p v-else class="hint dialog-nosuggest">
          该条无建议（三级均未命中），请在「标准岗位」下拉中人工指定。
        </p>

        <div class="dialog-field">
          <span class="pick-label">标准岗位（必选）</span>
          <select
            v-model="dialogSelection"
            class="control position-select"
            :aria-label="`标准岗位 ${dialogItem.id}`"
          >
            <option value="">请选择标准岗位</option>
            <optgroup
              v-for="group in positionGroups"
              :key="group.category"
              :label="group.category"
            >
              <option v-for="p in group.items" :key="p.id" :value="p.id">{{ p.name }}</option>
            </optgroup>
          </select>
        </div>

        <div class="dialog-field">
          <span class="pick-label">确认备注（可选）</span>
          <input
            v-model="dialogNote"
            class="control"
            type="text"
            :aria-label="`确认备注 ${dialogItem.id}`"
          />
        </div>

        <p v-if="dialogError" class="error-note" role="alert">{{ dialogError }}</p>

        <footer class="dialog-foot">
          <button type="button" class="btn-cancel" @click="closeDialog">取消</button>
          <button
            type="button"
            class="btn-confirm"
            :disabled="!dialogSelection || confirmingId === dialogItem.id"
            @click="confirmFromDialog"
          >
            {{ confirmingId === dialogItem.id ? '正在确认…' : '确认归一' }}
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
.queue {
  margin-bottom: var(--ti-space-4);
}

.title {
  margin: 0;
  font-size: var(--ti-font-xl);
}

.subtitle,
.hint,
.queue-reason,
.state-note {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.card-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.notice,
.queue {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
}

.queue-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
  margin-bottom: var(--ti-space-3);
}

.filter {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-2);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

/* 控件（输入/下拉）保持自身规格；btn-outline 的尺寸由 content-pages.css 统一接管 */
.control {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text);
  height: var(--ti-control-height);
  border-radius: var(--ti-radius-sm);
  border: 1px solid var(--ti-color-border-strong);
  background: var(--ti-color-bg-elevated);
  padding: 0 var(--ti-space-3);
  transition: border-color var(--ti-motion-fast) ease;
}

.btn-outline {
  font: inherit;
  color: var(--ti-color-text);
  border-radius: var(--ti-radius-sm);
  border: 1px solid var(--ti-color-border-strong);
  background: var(--ti-color-bg-elevated);
}

.control:hover,
.btn-outline:hover:not(:disabled) {
  border-color: var(--ti-color-primary-light);
}

.control:focus {
  border-color: var(--ti-color-primary);
  /* 焦点环交给全局 :focus-visible，这里只点亮边框，避免双层描边 */
  outline-offset: 1px;
}

/* select 接管系统箭头：appearance 去掉默认样式，自绘一枚居中箭头 */
select.control {
  appearance: none;
  padding-right: var(--ti-space-6);
  background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='12' height='12' viewBox='0 0 12 12'%3E%3Cpath d='M2.5 4.5L6 8l3.5-3.5' fill='none' stroke='%236b7280' stroke-width='1.5' stroke-linecap='round' stroke-linejoin='round'/%3E%3C/svg%3E");
  background-repeat: no-repeat;
  background-position: right 10px center;
  cursor: pointer;
}

.btn-outline {
  cursor: pointer;
}

.btn-outline:disabled {
  color: var(--ti-color-text-disabled);
  cursor: not-allowed;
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

.rows {
  list-style: none;
  margin: 0;
  padding: 0;
}

/* 每条一张卡片：原来的 border-top 分隔在建议+下拉+备注的高内容下显得没有分组感 */
.row {
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  background: var(--ti-color-bg-elevated);
  padding: var(--ti-space-3) var(--ti-space-4);
  margin-top: var(--ti-space-3);
}

.row-head {
  display: flex;
  align-items: center;
  gap: var(--ti-space-3);
}

.raw-name {
  font-size: var(--ti-font-md);
  font-weight: 600;
}

/* 状态双通道：文案 + 浅底徽标，不只靠颜色 */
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

.suggestions {
  margin: var(--ti-space-3) 0 0;
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-3);
}

legend {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
  padding: 0 var(--ti-space-1);
}

.suggestion {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: var(--ti-space-2);
  padding: var(--ti-space-1) 0;
  margin: 0;
  font-size: var(--ti-font-md);
  cursor: pointer;
}

.suggestion input[type='radio'] {
  accent-color: var(--ti-color-primary);
  margin: 0;
}

.s-name {
  font-weight: 600;
}

.s-score,
.s-reason {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

/* 标签在控件上方竖排：横排时「标准岗位（必选）」与下拉挤在一行，控件显得随手放的 */
.row-actions {
  display: flex;
  align-items: center;
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-3);
}

.pager {
  display: flex;
  align-items: center;
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-4);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

/* 每页条数放左侧，翻页按钮靠右：两者语义不同，不并排挤在一起 */
.pager-size {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-2);
  margin-right: auto;
}

.pager-size-select {
  width: 88px;
}

.pager-info {
  font-variant-numeric: tabular-nums;
}

/* 卡片入口按钮：唯一主操作，实心主色；岗位全集不可用时禁用。
   尺寸（高/内边距/字号/字重）由 content-pages.css 统一规格接管 */
.btn-open-dialog {
  color: var(--ti-color-text-inverse);
  background: var(--ti-color-primary);
  border: 1px solid var(--ti-color-primary);
  cursor: pointer;
}

.btn-open-dialog:hover:not(:disabled) {
  background: var(--ti-color-primary-hover);
  border-color: var(--ti-color-primary-hover);
}

.btn-open-dialog:disabled {
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-hover);
  border-color: var(--ti-color-border);
  cursor: not-allowed;
}

.picked-name {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

/* 弹层骨架：与 ManualEntryDialog 同一套（深藏青遮罩 + 白面板 + 头部× + 底部按钮） */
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
  max-width: 620px;
  max-height: 90vh;
  overflow-y: auto;
  background: var(--ti-color-bg-elevated);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-md);
  padding: var(--ti-space-5);
}

.dialog-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
}

.dialog-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.btn-close {
  font: inherit;
  font-size: var(--ti-font-md);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-4);
  cursor: pointer;
}

/* 弹层按钮尺寸由 content-pages.css 统一规格接管，只留配色 */
.btn-cancel,
.btn-confirm {
  font: inherit;
  border-radius: var(--ti-radius-sm);
  cursor: pointer;
}

.btn-close {
  color: var(--ti-color-text-secondary);
  background: transparent;
  border: 0;
}

.dialog-note {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.dialog-field {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--ti-space-2);
  margin-top: var(--ti-space-3);
}

.position-select {
  min-width: 280px;
}

.pick-label {
  font-size: var(--ti-font-sm);
  font-weight: 600;
  color: var(--ti-color-text);
}

.dialog-nosuggest {
  margin-top: var(--ti-space-3);
}

.dialog-foot {
  display: flex;
  justify-content: flex-end;
  gap: var(--ti-space-2);
  margin-top: var(--ti-space-4);
}

.btn-cancel {
  color: var(--ti-color-primary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
}

.btn-confirm {
  color: var(--ti-color-text-inverse);
  background: var(--ti-color-primary);
  border: 1px solid var(--ti-color-primary);
}

.btn-confirm:disabled {
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-hover);
  border-color: var(--ti-color-border);
  cursor: not-allowed;
}

.btn-close:focus-visible,
.btn-cancel:focus-visible,
.btn-confirm:focus-visible,
.btn-open-dialog:focus-visible {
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

</style>
