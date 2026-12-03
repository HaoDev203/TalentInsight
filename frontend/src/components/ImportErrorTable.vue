<script setup lang="ts">
import { ref } from 'vue'
import type { ImportRowResultVO } from '@/types/api.generated'

/**
 * 失败清单（tasks 6.5.5 / AC-02、AC-09）。
 *
 * <p>三列固定：行号、字段、原因。导出走浏览器端 CSV：后端没有错误清单下载端点，
 * 拼一个不存在的下载 URL 只会拿到 404 或网关兜底页，还会让用户以为是导出成功。
 *
 * <p>明细行数与结果页失败行数并列显示；不一致时显式告警，不补齐、不臆造行。
 */
const props = withDefaults(
  defineProps<{
    rows: ImportRowResultVO[]
    failedCount?: number | null
    loading?: boolean
    error?: string | null
  }>(),
  { failedCount: null, loading: false, error: null },
)

const exportHint = ref('')

function csvCell(value: unknown): string {
  const text = value === null || value === undefined || value === '' ? '—' : String(value)
  return `"${text.replace(/"/g, '""')}"`
}

function exportCsv(): void {
  if (props.rows.length === 0) return
  const lines = [
    ['行号', '字段', '原因'].map(csvCell).join(','),
    ...props.rows.map((row) =>
      [row.rowNo, row.errorField, row.reason].map(csvCell).join(','),
    ),
  ]
  // 后端不提供下载端点，Blob + a[download] 全在浏览器内完成
  if (typeof URL.createObjectURL !== 'function') {
    exportHint.value = '当前环境不支持浏览器端生成下载文件'
    return
  }
  const blob = new Blob([`\ufeff${lines.join('\r\n')}`], {
    type: 'text/csv;charset=utf-8',
  })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = '导入失败清单.csv'
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
  exportHint.value = `已导出 ${props.rows.length} 条失败明细`
}
</script>

<template>
  <div class="error-table">
    <div class="head">
      <p class="count">
        失败明细 {{ rows.length }} 条 / 结果页失败行数 {{ failedCount ?? '—' }}
      </p>
      <button
        type="button"
        class="btn-export"
        :disabled="rows.length === 0"
        @click="exportCsv"
      >
        导出错误清单（CSV）
      </button>
    </div>

    <p v-if="failedCount !== null && failedCount !== rows.length" class="mismatch">
      明细行数与失败行数不一致，请检查服务端分页或状态筛选；此处不补齐、不臆造行。
    </p>

    <p v-if="loading" class="state">正在加载失败明细…</p>
    <p v-else-if="error" class="state state--error">失败明细加载失败：{{ error }}</p>
    <p v-else-if="rows.length === 0" class="state">无符合条件数据</p>
    <table v-else class="rows">
      <thead>
        <tr>
          <th scope="col">行号</th>
          <th scope="col">字段</th>
          <th scope="col">原因</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="row in rows" :key="row.rowNo">
          <td>{{ row.rowNo }}</td>
          <td>{{ row.errorField || '—' }}</td>
          <td>{{ row.reason || '—' }}</td>
        </tr>
      </tbody>
    </table>

    <p v-if="exportHint" class="export-hint">{{ exportHint }}</p>
  </div>
</template>

<style scoped>
.error-table {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-sm);
  padding: var(--ti-space-4);
  margin-top: var(--ti-space-4);
}

.head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.count {
  margin: 0;
  font-size: var(--ti-font-md);
  font-weight: 600;
  color: var(--ti-color-text);
}

.btn-export {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-primary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-3);
  cursor: pointer;
}

.btn-export:disabled {
  color: var(--ti-color-text-disabled);
  border-color: var(--ti-color-border);
  cursor: not-allowed;
}

.btn-export:focus-visible {
  outline: var(--ti-focus-ring-width) solid var(--ti-focus-ring-color);
  outline-offset: var(--ti-focus-ring-offset);
}

.mismatch {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-2) var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-warning-bg);
  color: var(--ti-color-warning-text);
  font-size: var(--ti-font-sm);
}

.state,
.export-hint {
  margin: var(--ti-space-3) 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.state--error {
  color: var(--ti-color-danger-text);
}

.rows {
  width: 100%;
  border-collapse: collapse;
  margin-top: var(--ti-space-3);
  font-size: var(--ti-font-md);
}

th,
td {
  padding: var(--ti-space-2) var(--ti-space-3);
  border-bottom: 1px solid var(--ti-color-border);
  text-align: left;
  color: var(--ti-color-text);
}

th {
  background: var(--ti-color-bg-hover);
  font-weight: 600;
  color: var(--ti-color-text-secondary);
}
</style>
