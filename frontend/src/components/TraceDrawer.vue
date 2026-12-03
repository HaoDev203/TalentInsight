<script setup lang="ts">
import { computed, watch } from 'vue'
import { getPostTrace } from '@/api/governance'
import { useAsync } from '@/composables/useAsync'
import UncomputableHint from '@/components/UncomputableHint.vue'
import type { TraceVO } from '@/types/api.generated'

/**
 * 单条记录溯源抽屉（tasks 6.6.4 / REQ-09 / AC-12）。
 *
 * <p>`TraceVO` 的 `source` 是通用 `Record`，后端未声明固定字段名，因此这里按
 * `QualityController.trace` 的实际键名（`channel` / `collectTime` / `origin`）并兼容
 * 常见别名保守取值；取不到就显示「未提供」，**不折成 0、不折成空白**。缺失不是「没有变化」，
 * 留白会被读成已核对过。原文链接是 AC-12 四要素之一，缺了 `origin` 会让它在真实
 * 后端下恒为「未提供」，四要素就不完整。
 *
 * <p>`foundAt` 为空时显式给出「未提供（记录未登记发现时间）」；原文链接只在
 * http/https 协议下渲染为可点链接，其余文本原样展示并标注不可用，避免注入。
 *
 * <p>抽屉只做展示：不新增编辑、删除入口。
 */
const props = withDefaults(
  defineProps<{
    modelValue: boolean
    postId?: string | null
    foundAt?: string | null
  }>(),
  { postId: null, foundAt: null },
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
}>()

const trace = useAsync<TraceVO, string>((signal, id) => getPostTrace(id ?? '', signal))
const state = trace.state
const isUncomputable = trace.isUncomputable

watch(
  [() => props.modelValue, () => props.postId],
  ([open, id]) => {
    if (open && id) {
      void load(id)
    } else {
      trace.cancel()
    }
  },
  { immediate: true },
)

async function load(id: string): Promise<void> {
  await trace.run(id)
  const data = trace.state.value.data
  if (data && (!data.source || typeof data.source !== 'object')) {
    trace.setReason('溯源响应缺少 source 来源信息，无法核对渠道与采集时间')
  }
}

const source = computed<Record<string, unknown>>(() => {
  const raw = state.value.data?.source
  return raw && typeof raw === 'object' && !Array.isArray(raw)
    ? (raw as Record<string, unknown>)
    : {}
})

function pickString(keys: string[]): string | null {
  for (const key of keys) {
    const value = source.value[key]
    if (typeof value === 'string' && value.trim()) return value
  }
  return null
}

const channel = computed(
  () => pickString(['sourceChannel', 'channel', 'source', '渠道']) ?? '未提供',
)
const collectedAt = computed(
  () => pickString(['collectedAt', 'collectTime', 'collectionTime', '采集时间']) ?? '未提供',
)
const originUrl = computed(() =>
  // 后端 source 写的是 origin（QualityController.trace），不能只认 originUrl/originalUrl
  pickString(['originUrl', 'originalUrl', 'origin', 'url', '原文链接']),
)
const foundAtText = computed(
  () => props.foundAt?.trim() || pickString(['foundAt']) || '未提供（记录未登记发现时间）',
)

const safeOriginUrl = computed(() => {
  const url = originUrl.value
  if (!url) return null
  try {
    const parsed = new URL(url)
    return parsed.protocol === 'http:' || parsed.protocol === 'https:' ? url : null
  } catch {
    return null
  }
})

function stringify(value: unknown): string {
  if (value === null || value === undefined) return '未提供'
  if (typeof value === 'object') return JSON.stringify(value)
  return String(value)
}

interface HistoryItem {
  label: string
  text: string
}

const history = computed<HistoryItem[]>(() => {
  const data = state.value.data
  if (!data) return []
  const items: HistoryItem[] = []
  const snapshots = Array.isArray(data.snapshots) ? data.snapshots : []
  const fixes = Array.isArray(data.fixes) ? data.fixes : []
  snapshots.forEach((item, index) => {
    items.push({ label: `快照 ${index + 1}`, text: stringify(item) })
  })
  fixes.forEach((item, index) => {
    items.push({ label: `处理 ${index + 1}`, text: stringify(item) })
  })
  return items
})

function close(): void {
  emit('update:modelValue', false)
}

function reload(): void {
  if (props.postId) void load(props.postId)
}
</script>

<template>
  <div v-if="modelValue" class="mask" @click.self="close">
    <aside class="drawer" role="dialog" aria-modal="true" aria-label="单条记录溯源">
      <header class="drawer-head">
        <h3 class="drawer-title">单条记录溯源</h3>
        <button type="button" class="btn-close" @click="close">关闭</button>
      </header>

      <p class="hint">溯源标识：{{ postId || '未提供' }}</p>

      <p v-if="state.loading" class="state">正在加载溯源信息…</p>
      <p v-else-if="state.error" class="error-note">
        溯源加载失败：{{ state.error }}
        <button type="button" class="btn-link" @click="reload">重试</button>
      </p>
      <UncomputableHint v-else-if="isUncomputable()" :reason="state.reason" />
      <template v-else-if="state.data">
        <dl class="info">
          <div class="info-row">
            <dt>渠道</dt>
            <dd>{{ channel }}</dd>
          </div>
          <div class="info-row">
            <dt>采集时间</dt>
            <dd>{{ collectedAt }}</dd>
          </div>
          <div class="info-row">
            <dt>发现时间（foundAt）</dt>
            <dd>{{ foundAtText }}</dd>
          </div>
          <div class="info-row">
            <dt>原文链接</dt>
            <dd>
              <a
                v-if="safeOriginUrl"
                :href="safeOriginUrl"
                target="_blank"
                rel="noopener noreferrer"
              >
                打开原文链接（{{ safeOriginUrl }}）
              </a>
              <span v-else-if="originUrl">链接不可用（{{ originUrl }}）</span>
              <span v-else>未提供</span>
            </dd>
          </div>
        </dl>

        <section class="history">
          <h4 class="history-title">处理历史</h4>
          <p v-if="history.length === 0" class="state">未提供处理历史</p>
          <ol v-else class="history-list">
            <li v-for="(item, index) in history" :key="index">
              <span class="history-label">{{ item.label }}</span>{{ item.text }}
            </li>
          </ol>
        </section>
      </template>
      <p v-else class="state">无符合条件数据</p>
    </aside>
  </div>
</template>

<style scoped>
.mask {
  position: fixed;
  inset: 0;
  z-index: 30;
  display: flex;
  justify-content: flex-end;
  background: rgba(31, 35, 41, 0.35);
}

.drawer {
  width: min(480px, 100%);
  height: 100%;
  overflow-y: auto;
  background: var(--ti-color-bg-elevated);
  box-shadow: var(--ti-shadow-md);
  padding: var(--ti-space-5);
}

.drawer-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
}

.drawer-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.btn-close,
.btn-link {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-primary);
  background: transparent;
  border: 0;
  cursor: pointer;
}

.btn-link {
  padding: 0 var(--ti-space-1);
  text-decoration: underline;
}

.btn-close:focus-visible,
.btn-link:focus-visible,
.info-row a:focus-visible {
  outline: var(--ti-focus-ring-width) solid var(--ti-focus-ring-color);
  outline-offset: var(--ti-focus-ring-offset);
}

.hint,
.state {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.state {
  margin-top: var(--ti-space-4);
  text-align: center;
  color: var(--ti-color-text-disabled);
}

.error-note {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-2) var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-danger-bg);
  color: var(--ti-color-danger-text);
  font-size: var(--ti-font-sm);
}

.info {
  margin: var(--ti-space-4) 0 0;
}

.info-row {
  display: grid;
  grid-template-columns: 150px 1fr;
  gap: var(--ti-space-3);
  padding: var(--ti-space-3) 0;
  border-bottom: 1px solid var(--ti-color-border);
  font-size: var(--ti-font-md);
}

dt {
  color: var(--ti-color-text-secondary);
}

dd {
  margin: 0;
  color: var(--ti-color-text);
  overflow-wrap: anywhere;
}

.info-row a {
  color: var(--ti-color-primary);
}

.history {
  margin-top: var(--ti-space-5);
}

.history-title {
  margin: 0;
  font-size: var(--ti-font-md);
  color: var(--ti-color-text-secondary);
}

.history-list {
  margin: var(--ti-space-3) 0 0;
  padding-left: var(--ti-space-5);
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text);
}

.history-list li {
  margin-bottom: var(--ti-space-2);
}

.history-label {
  margin-right: var(--ti-space-2);
  padding: 1px var(--ti-space-2);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-hover);
  color: var(--ti-color-text-secondary);
}
</style>
