<script setup lang="ts">
import { computed, ref, watch } from 'vue'

/**
 * 通用数据表（tasks 6.2.3，plan 6.1 分页出参）。
 *
 * <p><b>服务端分页与前端排序不冲突。</b>`serverSort` 为真时点表头只发 `sort-change`，
 * 一行都不在本地重排——否则用户看到的是「当前这一页内排了序」，却以为整张表已按该列排序。
 * 只有纯前端数据（没有服务端分页）才做本地重排。
 *
 * <p>排序控件是真正的 `<button>`，键盘可达；`total` 允许 `string`（后端 `long`
 * 按全局 Long→String 序列化下发），不擅自折算成「第 1 页 0 条」。
 */
interface Column {
  key: string
  label: string
  sortable?: boolean
  width?: string | number
}

type SortOrder = 'asc' | 'desc'

interface SortChange {
  key: string
  order: SortOrder
}

const props = defineProps<{
  columns: Column[]
  rows: Record<string, unknown>[]
  total?: string | number
  page?: number
  size?: number
  loading?: boolean
  emptyText?: string
  serverSort?: boolean
}>()

const emit = defineEmits<{
  (e: 'update:page', value: number): void
  (e: 'update:size', value: number): void
  (e: 'sort-change', value: SortChange): void
  (e: 'export'): void
}>()

const innerPage = ref(1)
const innerSize = ref(20)
const currentPage = computed(() => props.page ?? innerPage.value)
const pageSize = computed(() => props.size ?? innerSize.value)
const emptyText = computed(() => props.emptyText ?? '无符合条件的数据')

watch(
  () => props.page,
  (value) => {
    if (value != null) innerPage.value = value
  },
)
watch(
  () => props.size,
  (value) => {
    if (value != null) innerSize.value = value
  },
)

const totalNumber = computed(() => {
  const value = Number(props.total ?? 0)
  return Number.isFinite(value) && value > 0 ? value : 0
})
const showPagination = computed(() => props.total != null)

const sortKey = ref<string | null>(null)
const sortOrder = ref<SortOrder>('asc')

function toggleSort(col: Column): void {
  if (!col.sortable) {
    return
  }
  if (sortKey.value === col.key) {
    sortOrder.value = sortOrder.value === 'asc' ? 'desc' : 'asc'
  } else {
    sortKey.value = col.key
    sortOrder.value = 'asc'
  }
  emit('sort-change', { key: col.key, order: sortOrder.value })
}

function ariaSort(col: Column): 'ascending' | 'descending' | 'none' {
  if (sortKey.value !== col.key) return 'none'
  return sortOrder.value === 'asc' ? 'ascending' : 'descending'
}

function sortMark(col: Column): string {
  if (sortKey.value !== col.key) return '↕'
  return sortOrder.value === 'asc' ? '↑' : '↓'
}

function compare(a: unknown, b: unknown): number {
  if (a == null && b == null) return 0
  if (a == null) return -1
  if (b == null) return 1
  if (typeof a === 'number' && typeof b === 'number') return a - b
  return String(a).localeCompare(String(b), 'zh-CN')
}

const displayRows = computed(() => {
  const rows = props.rows ?? []
  // 服务端排序时原样渲染：本地重排会与服务端分页打架
  if (props.serverSort || !sortKey.value) {
    return rows
  }
  const key = sortKey.value
  const factor = sortOrder.value === 'asc' ? 1 : -1
  return [...rows].sort((a, b) => compare(a[key], b[key]) * factor)
})

function cellText(value: unknown): string {
  if (value === null || value === undefined || value === '') {
    return '—'
  }
  if (Array.isArray(value)) {
    return value.map(cellText).join('、')
  }
  if (typeof value === 'object') {
    return JSON.stringify(value)
  }
  return String(value)
}

function widthStyle(col: Column): Record<string, string> | undefined {
  if (col.width == null) return undefined
  return { width: typeof col.width === 'number' ? `${col.width}px` : col.width }
}

function onPageChange(value: number): void {
  innerPage.value = value
  emit('update:page', value)
}

function onSizeChange(value: number): void {
  innerSize.value = value
  emit('update:size', value)
}

function onExport(): void {
  emit('export')
}
</script>

<template>
  <div class="data-table">
    <div class="toolbar">
      <slot name="actions">
        <el-button size="small" @click="onExport">导出</el-button>
      </slot>
    </div>

    <div class="table-wrap">
      <table>
        <thead>
          <tr>
            <th
              v-for="col in columns"
              :key="col.key"
              scope="col"
              :style="widthStyle(col)"
              :aria-sort="ariaSort(col)"
            >
              <button
                v-if="col.sortable"
                type="button"
                class="sort-btn"
                :aria-label="`按${col.label}排序`"
                @click="toggleSort(col)"
              >
                {{ col.label }}<span class="sort-mark" aria-hidden="true">{{ sortMark(col) }}</span>
              </button>
              <span v-else>{{ col.label }}</span>
            </th>
          </tr>
        </thead>
        <tbody>
          <template v-if="loading">
            <tr>
              <td :colspan="columns.length" class="state">正在加载…</td>
            </tr>
          </template>
          <template v-else-if="displayRows.length === 0">
            <tr>
              <td :colspan="columns.length" class="state">{{ emptyText }}</td>
            </tr>
          </template>
          <template v-else>
            <tr v-for="(row, index) in displayRows" :key="index">
              <td v-for="col in columns" :key="col.key">{{ cellText(row[col.key]) }}</td>
            </tr>
          </template>
        </tbody>
      </table>
    </div>

    <el-pagination
      v-if="showPagination"
      class="pager"
      :current-page="currentPage"
      :page-size="pageSize"
      :page-sizes="[10, 20, 50, 100]"
      :total="totalNumber"
      layout="total, sizes, prev, pager, next"
      background
      @update:current-page="onPageChange"
      @update:page-size="onSizeChange"
    />
  </div>
</template>

<style scoped>
.data-table {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-sm);
  padding: var(--ti-space-4);
}

.toolbar {
  display: flex;
  justify-content: flex-end;
  margin-bottom: var(--ti-space-3);
}

.table-wrap {
  overflow-x: auto;
}

table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--ti-font-md);
}

/* 表头浅底 + 12px 灰字：竖着扫一列时，表头不该和正文一样重 */
th {
  padding: var(--ti-space-2) var(--ti-space-3);
  text-align: left;
  font-size: var(--ti-font-sm);
  font-weight: 600;
  letter-spacing: 0.2px;
  color: var(--ti-color-text-secondary);
  background: var(--ti-color-bg-subtle);
  border-bottom: 1px solid var(--ti-color-border);
  white-space: nowrap;
}

th:first-child {
  border-top-left-radius: var(--ti-radius-sm);
}

th:last-child {
  border-top-right-radius: var(--ti-radius-sm);
}

td {
  padding: var(--ti-space-2) var(--ti-space-3);
  border-bottom: 1px solid var(--ti-color-border);
  color: var(--ti-color-text);
}

tbody tr:hover td {
  background: var(--ti-color-bg-hover);
}

tbody tr:last-child td {
  border-bottom: 0;
}

.sort-btn {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-1);
  font: inherit;
  font-weight: 600;
  color: inherit;
  background: transparent;
  border: 0;
  padding: 0;
  cursor: pointer;
}

.sort-mark {
  color: var(--ti-color-text-disabled);
  font-size: var(--ti-font-xs);
}

.state {
  padding: var(--ti-space-6) var(--ti-space-3);
  text-align: center;
  color: var(--ti-color-text-secondary);
}

.pager {
  margin-top: var(--ti-space-4);
  justify-content: flex-end;
}
</style>
