<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import {
  BATCH_CONFIRM_UNAVAILABLE,
  confirmNormalize,
  listPendingTitles,
  type PendingTitleParams,
} from '@/api/governance'
import type { PageResult } from '@/api/request'
import { useAsync } from '@/composables/useAsync'
import type { PendingTitleVO } from '@/types/api.generated'

/**
 * 待归一区（tasks 6.7.2 / SCN-02 / REQ-05 / AC-06，D-11）。
 *
 * <p><b>批量确认按用户裁决登记为「端点缺失」，不伪装。</b>后端只有逐条
 * `POST /governance/job-titles/{id}/normalize`，`api/governance.ts` 也只导出
 * `confirmNormalize`，批量函数 `confirmNormalizeBatch()` 是显式 `unavailable()`。
 * 用 `Promise.all` 循环 N 次逐条端点，产生的是 N 个独立事务、N 条独立留痕，
 * 失败时还会留下一半已确认的数据——它长得像「一次批量」，实际不是。
 * 因此本页只展示原因常量 + 一个禁用入口，**点它不发任何请求**。
 *
 * <p><b>建议与理由都来自 VO 原文</b>：`PendingTitleVO.suggestions[].reason`
 * 与队列级 `suggestionReason` 直接渲染，不在前端臆造命中依据（D-11）。
 *
 * <p><b>未确认项只标「待确认」</b>。队列本身就是 `std_position_id` 为空的记录，
 * 后端 VO 里也没有「归一状态」字段；把未确认项写成「已归一」会让用户以为
 * 这条已经进标准岗位库。确认成功后才标「已确认」，并刷新队列。
 */
const query = reactive<PendingTitleParams>({ page: 1, size: 20, keyword: '' })

const queue = useAsync<PageResult<PendingTitleVO>, PendingTitleParams>((signal, params) =>
  listPendingTitles(params ?? {}, signal),
)
const state = queue.state

const selection = reactive<Record<string, string>>({})
const notes = reactive<Record<string, string>>({})
const confirmedIds = ref<Set<string>>(new Set())
const confirmingId = ref('')
const actionError = ref('')

const rows = computed<PendingTitleVO[]>(() => state.value.data?.list ?? [])
const total = computed(() => state.value.data?.total ?? '0')
const totalNumber = computed(() => Number(total.value) || 0)
const hasPrev = computed(() => query.page! > 1)
const hasNext = computed(() => query.page! * query.size! < totalNumber.value)

async function load(): Promise<void> {
  await queue.run({ ...query })
  // 默认选中每条的首个建议：既避免「没选就确认」，也让键盘用户不必先逐个点选
  for (const item of rows.value) {
    if (!selection[item.id] && item.suggestions.length > 0) {
      selection[item.id] = item.suggestions[0].stdPositionId
    }
  }
}

async function confirmOne(item: PendingTitleVO): Promise<void> {
  const stdPositionId = selection[item.id]
  if (!stdPositionId || confirmingId.value) return
  actionError.value = ''
  confirmingId.value = item.id
  try {
    await confirmNormalize(item.id, { stdPositionId, note: notes[item.id] ?? '' })
    confirmedIds.value = new Set(confirmedIds.value).add(item.id)
    // 只刷新当前队列，不重置关键词/页码；后端 pending 队列不再返回已归一的记录
    await load()
  } catch (err) {
    actionError.value = err instanceof Error ? err.message : '确认失败'
  } finally {
    confirmingId.value = ''
  }
}

function onFilterChange(): void {
  query.page = 1
  void load()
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
      <h2 class="title">待归一区</h2>
      <p class="subtitle">
        归一建议按命中依据随队列返回；确认走逐条端点，重复确认由服务端返回 40901。
      </p>
    </header>

    <!-- 批量确认不可用：显式登记原因，按钮禁用且无点击处理，0 次请求 -->
    <section class="notice" aria-label="批量确认端点登记">
      <h3 class="card-title">批量确认：端点缺失登记</h3>
      <p class="notice-reason" role="status">{{ BATCH_CONFIRM_UNAVAILABLE }}</p>
      <button type="button" class="btn-batch" disabled>批量确认（不可用）</button>
      <p class="hint">
        后端只提供逐条 <code>POST /governance/job-titles/{id}/normalize</code>。逐条循环会产生
        N 个独立事务与 N 条独立留痕，不是一次批量确认；本页不提供该入口，也不以
        <code>Promise.all</code> 伪装。确认请逐条操作。
      </p>
    </section>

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
            <label v-for="s in item.suggestions" :key="s.stdPositionId" class="suggestion">
              <input
                v-model="selection[item.id]"
                type="radio"
                :name="`normalize-${item.id}`"
                :value="s.stdPositionId"
              />
              <span class="s-name">{{ s.positionName }}</span>
              <span class="s-score">匹配 {{ s.score }}</span>
              <span class="s-reason">理由：{{ s.reason }}</span>
            </label>
            <p v-if="item.suggestions.length === 0" class="hint">
              该条无建议，需先在标准岗位库定位后再逐条确认。
            </p>
          </fieldset>

          <div class="row-actions">
            <input
              v-model="notes[item.id]"
              class="control"
              type="text"
              placeholder="确认备注（可选）"
              :aria-label="`确认备注 ${item.id}`"
            />
            <button
              type="button"
              class="btn-confirm"
              :disabled="!selection[item.id] || confirmingId === item.id"
              @click="confirmOne(item)"
            >
              确认归一
            </button>
          </div>
        </li>
      </ul>

      <div v-if="rows.length > 0" class="pager">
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

.notice {
  margin-bottom: var(--ti-space-4);
  border-left: 3px solid var(--ti-color-warning);
}

.notice-reason {
  margin: var(--ti-space-3) 0;
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-warning-bg);
  color: var(--ti-color-warning-text);
  font-size: var(--ti-font-md);
  font-weight: 600;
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

.control,
.btn-outline,
.btn-batch,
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

.btn-batch {
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-hover);
  cursor: not-allowed;
}

.btn-confirm {
  color: var(--ti-color-primary);
  cursor: pointer;
}

.btn-confirm:disabled {
  color: var(--ti-color-text-disabled);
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
  font-size: var(--ti-font-md);
  cursor: pointer;
}

.s-name {
  font-weight: 600;
}

.s-score,
.s-reason {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.row-actions {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  margin-top: var(--ti-space-3);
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
