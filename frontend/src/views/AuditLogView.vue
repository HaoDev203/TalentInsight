<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import DataTable from '@/components/DataTable.vue'
import { exportOpLogs, listOpLogs, type OpLogQueryParams } from '@/api/system'
import type { OpLogVO } from '@/types/api.generated'
import { useAsync } from '@/composables/useAsync'

/**
 * 审计日志（tasks 6.11.4 / SCN-09 / REQ-36 / AC-43）。
 *
 * <p><b>只读是硬边界。</b>`AuditController` 只有 GET（查询 / 导出），路由层对 PUT/DELETE
 * 返回 405/404（4.7.3 已断言）；本页表格的工具栏只放「导出 CSV」，不渲染编辑、删除、
 * 新增入口——D 类操作不可见即可，不是仅 disabled，也不是先渲染再藏起来。
 *
 * <p><b>导出走后端 blob 流。</b>`exportOpLogs` 已设 `responseType: 'blob'`，返回的是不套
 * `ApiResponse` 信封的 CSV；这里只做浏览器内保存，不把列表数据另拼一份 CSV（那样导出与
 * 服务端台账会有两套内容来源）。拿到 JSON/HTML 疑似错误响应时拒绝保存，不落成假文件。
 *
 * <p><b>limit 不预填。</b>缺省由服务端取最近 200 条、上限 1000；纯数组出参没有分页字段，
 * 故 DataTable 不传 total，不折成「第 1 页 0 条」。
 */
const limitInput = ref('')
const limitValid = computed(() => {
  const raw = limitInput.value.trim()
  if (!raw) return true
  const value = Number(raw)
  return /^\d+$/.test(raw) && Number.isInteger(value) && value > 0
})

const queryParams = computed<OpLogQueryParams>(() => {
  const raw = limitInput.value.trim()
  return raw ? { limit: Number(raw) } : {}
})

const logs = useAsync<OpLogVO[], OpLogQueryParams>((signal, params) => listOpLogs(params ?? {}, signal))
const state = logs.state

const columns = [
  { key: 'occurredAt', label: '发生时间' },
  { key: 'eventType', label: '事件类型' },
  { key: 'username', label: '操作人' },
  { key: 'userId', label: '用户标识' },
  { key: 'action', label: '动作' },
  { key: 'module', label: '模块' },
  { key: 'bizType', label: '业务类型' },
  { key: 'bizId', label: '业务 ID' },
  { key: 'result', label: '结果' },
  { key: 'traceId', label: 'traceId' },
]

const rows = computed<Record<string, unknown>[]>(() =>
  (state.value.data ?? []).map((log) => ({
    occurredAt: log.occurredAt || '未提供',
    eventType: log.eventType || '未提供',
    username: log.username || '未提供',
    userId: log.userId || '未提供',
    action: log.action || '未提供',
    module: log.module || '未提供',
    bizType: log.bizType || '—',
    bizId: log.bizId || '—',
    result: log.result || '未提供',
    traceId: log.traceId || '未提供',
  })),
)

function load(): void {
  if (!limitValid.value) return
  void logs.run(queryParams.value)
}

onMounted(load)

const exporting = ref(false)
const exportError = ref('')
const exportHint = ref('')

function assertCsvBlob(blob: unknown): asserts blob is Blob {
  if (!(blob instanceof Blob)) throw new Error('导出响应不是文件流，未保存')
  if (blob.size === 0) throw new Error('导出内容为空，未保存文件')
  // CSV 的 MIME 是 text/csv；JSON/HTML 说明拿到的是网关兜底页或错误信封
  if (/json|html/i.test(blob.type)) {
    throw new Error(`服务端返回的不是 CSV（${blob.type || '未知类型'}，疑似错误响应），未保存`)
  }
}

function saveBlob(blob: Blob, filename: string): void {
  if (typeof URL.createObjectURL !== 'function') {
    throw new Error('当前环境不支持浏览器端保存文件')
  }
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}

async function onExport(): Promise<void> {
  if (exporting.value || !limitValid.value) return
  exporting.value = true
  exportError.value = ''
  exportHint.value = ''
  try {
    const blob = await exportOpLogs(queryParams.value)
    assertCsvBlob(blob)
    saveBlob(blob, 'op-logs.csv')
    exportHint.value = `已保存 op-logs.csv（${blob.size} 字节）；导出与查询使用相同的 limit。`
  } catch (err) {
    exportError.value = err instanceof Error ? err.message : '导出失败'
  } finally {
    exporting.value = false
  }
}
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">审计日志</h2>
      <p class="subtitle">只读查询与导出；界面无编辑 / 删除入口。查询与导出本身也是审计对象（REQ-36）。</p>
    </header>

    <section class="section">
      <div class="section-head">
        <h3 class="section-title">操作日志</h3>
        <div class="filters">
          <label class="field">
            本次最多查看条数（limit）
            <input v-model="limitInput" class="control" type="text" inputmode="numeric" placeholder="留空" />
          </label>
          <button type="button" class="btn" :disabled="!limitValid || state.loading" @click="load">查询</button>
        </div>
      </div>
      <p class="hint">
        留空由服务端取最近 200 条，上限 1000（超出按上限夹取）；0 / 负数由服务端按 40001 拒绝。
        出参是纯数组，没有分页字段，故不显示分页控件。
      </p>
      <p v-if="!limitValid" class="state state--error">limit 必须是正整数，不预填「全部」。</p>

      <p v-if="state.loading" class="state">正在读取审计日志…</p>
      <p v-else-if="state.error" class="state state--error">
        日志加载失败：{{ state.error }}
        <button type="button" class="btn-link" @click="load">重试</button>
      </p>
      <template v-else>
        <DataTable
          :columns="columns"
          :rows="rows"
          :loading="state.loading"
          empty-text="本次查询无审计日志"
        >
          <template #actions>
            <button type="button" class="btn btn--export" :disabled="exporting" @click="onExport">
              {{ exporting ? '正在导出…' : '导出 CSV' }}
            </button>
          </template>
        </DataTable>
        <p v-if="rows.length === 0" class="state state--empty">
          空结果只表示本次查询没有记录，不代表日志被清空；审计日志只增不删（REQ-36）。
        </p>
        <p v-if="exporting" class="state">正在从服务端获取 CSV 流…</p>
        <p v-else-if="exportError" class="state state--error">
          导出失败：{{ exportError }}
          <button type="button" class="btn-link" @click="onExport">重试</button>
        </p>
        <p v-else-if="exportHint" class="state state--ok">{{ exportHint }}</p>
      </template>
    </section>

    <section class="notice">
      <p class="notice-title">只读边界</p>
      <ul class="notice-list">
        <li>工具栏只含「导出 CSV」：无编辑、删除、新增按钮（D 类操作不可见，不只是禁用）。</li>
        <li>后端 <code>/system/op-logs</code> 只有 GET，导出为只读流；PUT / DELETE 由路由层返回 405/404。</li>
        <li>仅审计员可查询与导出，其余角色由服务端返回 40301，前端菜单可见性不作安全边界（plan 7.1）。</li>
      </ul>
    </section>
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
.hint {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.section,
.notice {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
  margin-bottom: var(--ti-space-4);
}

.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.section-title,
.notice-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.filters {
  display: flex;
  align-items: center;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.field {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-2);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.control {
  font: inherit;
  font-size: var(--ti-font-sm);
  width: 96px;
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-elevated);
  color: var(--ti-color-text);
  padding: var(--ti-space-2) var(--ti-space-3);
}

.btn {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-primary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-3);
  cursor: pointer;
}

.btn:disabled {
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-hover);
  border-color: var(--ti-color-border);
  cursor: not-allowed;
}

.btn--export {
  font-weight: 600;
}

.btn-link {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-primary);
  background: transparent;
  border: 0;
  padding: 0 var(--ti-space-1);
  text-decoration: underline;
  cursor: pointer;
}

.state {
  margin: var(--ti-space-3) 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.state--error {
  color: var(--ti-color-danger-text);
}

.state--empty {
  color: var(--ti-color-text-disabled);
}

.state--ok {
  color: var(--ti-color-success-text);
}

.notice {
  border-left: 3px solid var(--ti-color-info);
}

.notice-list {
  margin: var(--ti-space-2) 0 0;
  padding-left: 18px;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.notice-list li {
  margin-bottom: var(--ti-space-1);
}

code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--ti-font-xs);
  background: var(--ti-color-bg-hover);
  padding: 1px 4px;
  border-radius: var(--ti-radius-sm);
}
</style>
