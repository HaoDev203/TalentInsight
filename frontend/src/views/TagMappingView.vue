<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import {
  BATCH_CONFIRM_UNAVAILABLE,
  confirmTagMapping,
  listUnmappedTags,
} from '@/api/governance'
import type { PageParams, PageResult } from '@/api/request'
import { useAsync } from '@/composables/useAsync'
import type { UnmappedTagVO } from '@/types/api.generated'

/**
 * 标签映射（tasks 6.7.3 / SCN-04 / REQ-15、REQ-16 / AC-20、AC-21、AC-55）。
 *
 * <p><b>逐条确认，不做批量。</b>后端只有 `POST /governance/tags/{id}/map`；
 * `api/governance.ts` 的 `confirmTagMappingBatch()` 是显式 `unavailable()`。
 * 本页显示缺失原因，不提供 `Promise.all` 循环出来的「批量采纳」。
 *
 * <p><b>登记偏差（R-08 / 建议字段）。</b>`UnmappedTagVO` 只有
 * `id / name / category / postCount`，没有 `map_suggested_id` 与
 * `map_confirmed_*`：后端未下发映射建议，也无从统计「改选率」。
 * 本页不臆造建议列表、不伪造改选率；目标标签由人工填写，采纳后即逐条确认。
 *
 * <p><b>三态可区分</b>：未填目标 = 「未映射」；填了但未确认 = 「已建议未确认」；
 * 确认成功 = 「已确认」。前两态都是未落库状态，不能画成同一个灰色标签。
 * 排序按引用频次降序、同频次按 id 升序（稳定，6.7.4），便于先处理高频标签。
 */
const query = reactive<PageParams>({ page: 1, size: 20 })

const tagsAsync = useAsync<PageResult<UnmappedTagVO>, PageParams>((signal, params) =>
  listUnmappedTags(params ?? {}, signal),
)
const state = tagsAsync.state

const drafts = reactive<Record<string, string>>({})
const confirmedIds = ref<Set<string>>(new Set())
const confirmingId = ref('')
const actionError = ref('')

const sortedTags = computed<UnmappedTagVO[]>(() =>
  [...(state.value.data?.list ?? [])].sort(
    (a, b) => b.postCount - a.postCount || a.id.localeCompare(b.id, 'zh-CN'),
  ),
)
const total = computed(() => state.value.data?.total ?? '0')
const totalNumber = computed(() => Number(total.value) || 0)
const hasPrev = computed(() => query.page! > 1)
const hasNext = computed(() => query.page! * query.size! < totalNumber.value)

type TagState = 'unmapped' | 'draft' | 'confirmed'

function tagState(tag: UnmappedTagVO): TagState {
  if (confirmedIds.value.has(tag.id)) return 'confirmed'
  if ((drafts[tag.id] ?? '').trim()) return 'draft'
  return 'unmapped'
}

const STATE_LABEL: Record<TagState, string> = {
  unmapped: '未映射',
  draft: '已建议未确认',
  confirmed: '已确认',
}

async function load(): Promise<void> {
  await tagsAsync.run({ ...query })
}

async function confirmOne(tag: UnmappedTagVO): Promise<void> {
  const targetTagId = (drafts[tag.id] ?? '').trim()
  if (!targetTagId || confirmingId.value) return
  actionError.value = ''
  confirmingId.value = tag.id
  try {
    await confirmTagMapping(tag.id, { targetTagId })
    confirmedIds.value = new Set(confirmedIds.value).add(tag.id)
    // 刷新当前页；已确认标签由服务端移出未映射队列，下钻不会丢筛选条件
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
})
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">标签映射 <span class="count">待办 {{ total }}</span></h2>
      <p class="subtitle">
        外部标签按引用频次降序排列；确认走逐条端点，已确认的映射不可覆盖（服务端 40901）。
      </p>
    </header>

    <section class="notice" aria-label="批量与建议字段登记">
      <p class="notice-reason" role="status">{{ BATCH_CONFIRM_UNAVAILABLE }}</p>
      <p class="hint">
        登记偏差：后端 <code>UnmappedTagVO</code> 未下发映射建议与确认结果字段，
        改选率（R-08）缺少统计输入，本页不臆造建议、不伪造改选率；目标标签请人工填写并逐条确认。
      </p>
    </section>

    <section class="list">
      <header class="list-head">
        <h3 class="card-title">未映射外部标签</h3>
        <button type="button" class="btn-outline" @click="load()">刷新列表</button>
      </header>

      <p v-if="state.error" class="error-note">
        标签加载失败：{{ state.error }}
        <button type="button" class="btn-link" @click="load()">重试</button>
      </p>
      <p v-else-if="state.loading" class="state-note">正在加载…</p>
      <p v-else-if="sortedTags.length === 0" class="state-note">无符合条件数据</p>
      <ul v-else class="rows">
        <li v-for="tag in sortedTags" :key="tag.id" class="row" :data-id="tag.id">
          <div class="row-head">
            <span class="tag-name">{{ tag.name }}</span>
            <span class="tag-meta">{{ tag.category || '未分类' }} · 引用 {{ tag.postCount }}</span>
            <span class="badge" :class="`badge--${tagState(tag)}`">
              {{ STATE_LABEL[tagState(tag)] }}
            </span>
          </div>
          <div class="row-actions">
            <label class="field">
              目标标签 id
              <input
                v-model="drafts[tag.id]"
                class="control"
                type="text"
                placeholder="填写标准技能标签 id"
                :aria-label="`目标标签 ${tag.id}`"
              />
            </label>
            <button
              type="button"
              class="btn-confirm"
              :disabled="!(drafts[tag.id] ?? '').trim() || confirmingId === tag.id || tagState(tag) === 'confirmed'"
              @click="confirmOne(tag)"
            >
              确认映射
            </button>
          </div>
          <p v-if="tagState(tag) === 'draft'" class="hint">
            已填写目标但尚未确认，当前仍是未落库状态。
          </p>
        </li>
      </ul>

      <div v-if="sortedTags.length > 0" class="pager">
        <button type="button" class="btn-outline" :disabled="!hasPrev" @click="goPage(-1)">上一页</button>
        <span>第 {{ query.page }} 页</span>
        <button type="button" class="btn-outline" :disabled="!hasNext" @click="goPage(1)">下一页</button>
      </div>
      <p v-if="actionError" class="error-note">{{ actionError }}</p>
    </section>
  </section>
</template>

<style scoped>
.page {
  max-width: var(--ti-content-max-width);
}

.head,
.notice,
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

.notice,
.list {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
}

.notice {
  border-left: 3px solid var(--ti-color-warning);
}

.notice-reason {
  margin: 0;
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-warning-bg);
  color: var(--ti-color-warning-text);
  font-size: var(--ti-font-md);
  font-weight: 600;
}

.list-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
  margin-bottom: var(--ti-space-3);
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
  align-items: center;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.tag-name {
  font-size: var(--ti-font-md);
  font-weight: 600;
}

.tag-meta {
  margin: 0;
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

.row-actions {
  display: flex;
  align-items: flex-end;
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-3);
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
.btn-confirm,
.btn-link {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text);
  border-radius: var(--ti-radius-sm);
  border: 1px solid var(--ti-color-border-strong);
  background: var(--ti-color-bg-elevated);
  padding: var(--ti-space-2) var(--ti-space-3);
}

.btn-confirm {
  color: var(--ti-color-primary);
  cursor: pointer;
}

.btn-confirm:disabled,
.btn-outline:disabled {
  color: var(--ti-color-text-disabled);
  border-color: var(--ti-color-border);
  cursor: not-allowed;
}

.btn-outline {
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

code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--ti-font-xs);
  background: var(--ti-color-bg-hover);
  padding: 1px 4px;
  border-radius: var(--ti-radius-sm);
}
</style>
