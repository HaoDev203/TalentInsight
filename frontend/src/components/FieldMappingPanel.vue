<script setup lang="ts">
import { computed, ref, watch } from 'vue'

/**
 * 字段映射面板（tasks 6.5.4）。
 *
 * <p>后端 `createTask` 只回 `{ taskId, status }`，**没有表头识别端点**，因此这里
 * 不假装拿到了自动识别的表头：表头由操作人员登记，系统列用原生下拉逐项对应。
 * 拖拽库属于「前端精简」裁决里被裁掉的部分，登记在交付偏差中。
 *
 * <p>必填列是否齐备由父视图据 `modelValue` 判定，本组件只负责采集映射与提示，
 * 不偷偷替用户补一个默认值——「下一步」必须真的被禁用。
 */
interface SystemField {
  key: string
  label: string
  required: boolean
}

const props = withDefaults(
  defineProps<{
    fields: SystemField[]
    modelValue: Record<string, string>
    initialHeaders?: string[]
  }>(),
  { initialHeaders: () => [] },
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: Record<string, string>): void
}>()

const headers = ref<string[]>([...props.initialHeaders])

watch(
  () => props.initialHeaders,
  (next) => {
    const merged = [...next]
    for (const item of headers.value) {
      if (!merged.includes(item)) merged.push(item)
    }
    headers.value = merged
  },
)

const headerDraft = ref('')

const missingRequired = computed(() =>
  props.fields
    .filter((field) => field.required && !props.modelValue[field.key])
    .map((field) => field.label),
)

function addHeaders(): void {
  const parts = headerDraft.value
    .split(/[,，、\n]/)
    .map((item) => item.trim())
    .filter(Boolean)
  for (const part of parts) {
    if (!headers.value.includes(part)) headers.value.push(part)
  }
  headerDraft.value = ''
}

function onSelect(key: string, event: Event): void {
  const value = (event.target as HTMLSelectElement).value
  const next = { ...props.modelValue }
  if (value) {
    next[key] = value
  } else {
    delete next[key]
  }
  emit('update:modelValue', next)
}
</script>

<template>
  <div class="mapping-panel">
    <p class="hint">
      后端未提供表头识别端点，请在下方登记文件中的表头，再为每个系统列选择对应表头；
      此处用下拉选择替代拖拽映射。
    </p>

    <div class="header-row">
      <input
        v-model="headerDraft"
        class="header-input"
        type="text"
        placeholder="表头名称，多个用逗号分隔"
        @keydown.enter="addHeaders"
      />
      <button type="button" class="btn-add-headers" @click="addHeaders">登记表头</button>
    </div>
    <p class="header-list">
      {{ headers.length ? `已登记表头：${headers.join('、')}` : '尚未登记表头' }}
    </p>

    <table class="mapping-table">
      <thead>
        <tr>
          <th scope="col">系统列</th>
          <th scope="col">要求</th>
          <th scope="col">对应表头</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="field in fields" :key="field.key">
          <td>
            {{ field.label }}
            <span class="field-key">{{ field.key }}</span>
          </td>
          <td>{{ field.required ? '必填' : '选填' }}</td>
          <td>
            <select
              class="mapping-select"
              :data-field="field.key"
              :value="modelValue[field.key] ?? ''"
              @change="onSelect(field.key, $event)"
            >
              <option value="">未映射</option>
              <option v-for="item in headers" :key="item" :value="item">{{ item }}</option>
            </select>
          </td>
        </tr>
      </tbody>
    </table>

    <p v-if="missingRequired.length" class="missing">
      未映射的必填列：{{ missingRequired.join('、') }}；「下一步」已禁用。
    </p>
    <p v-else class="mapped">必填列均已映射。</p>
  </div>
</template>

<style scoped>
.mapping-panel {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-sm);
  padding: var(--ti-space-4);
}

.hint,
.header-list,
.missing,
.mapped {
  margin: 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.header-row {
  display: flex;
  gap: var(--ti-space-2);
  margin: var(--ti-space-3) 0;
  flex-wrap: wrap;
}

.header-input {
  flex: 1 1 280px;
  font: inherit;
  font-size: var(--ti-font-md);
  color: var(--ti-color-text);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-3);
}

.header-input:focus-visible,
.mapping-select:focus-visible,
.btn-add-headers:focus-visible {
  outline: var(--ti-focus-ring-width) solid var(--ti-focus-ring-color);
  outline-offset: var(--ti-focus-ring-offset);
}

.btn-add-headers {
  font: inherit;
  font-size: var(--ti-font-md);
  color: var(--ti-color-primary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-4);
  cursor: pointer;
}

.btn-add-headers:hover {
  background: var(--ti-color-bg-hover);
}

.mapping-table {
  width: 100%;
  border-collapse: collapse;
  margin-top: var(--ti-space-2);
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

.field-key {
  margin-left: var(--ti-space-2);
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-disabled);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.mapping-select {
  width: 100%;
  max-width: 260px;
  font: inherit;
  font-size: var(--ti-font-md);
  color: var(--ti-color-text);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2);
}

.missing {
  margin-top: var(--ti-space-3);
  color: var(--ti-color-danger-text);
}

.mapped {
  margin-top: var(--ti-space-3);
  color: var(--ti-color-success-text);
}
</style>
