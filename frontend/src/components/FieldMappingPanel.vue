<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { PROVINCES } from '@/constants/provinces'

/**
 * 字段映射面板（tasks 6.5.4；省份与城市提示见 6.5.5）。
 *
 * <p><b>两级来源</b>：表头别名命中（后端给的「完全匹配」）与模型语义匹配（T-05，
 * ai-prompts §5）都由父视图灌进 `suggestions`，本组件只负责呈现与让用户改。
 * 智能识别的**调用**放在父视图：本组件是纯展示 + 采集，调用一次就烧一次额度，
 * 不该因为一次重渲染或一次 props 变化被重复触发。
 *
 * <p><b>「待确认」不预填</b>：那是模型自己拿不准的标记。若把它当成确定映射填进下拉，
 * 用户看到「已配好」就直接点下一步，错误映射会一路进到入库——
 * 而这类错误在界面上看不出来（来源三要素被改写）。
 *
 * <p><b>为什么要在这里选省份</b>：导入时对未建档企业要按「省份 + 城市」建档（P-42 裁决），
 * 而模板没有省份列。省份是一个**整批常量**，不是某一列的映射，所以它只能作为面板上的
 * 独立选择项，与映射一起提交。用下拉而不让用户输入：「江苏」与「江苏省」在输入框里
 * 看起来都对，提交后却只有前者能被 D-36 的 31 值约束接受。
 *
 * <p><b>城市提示是证据，不是装饰</b>：省份整批只有一个值，混省文件会把后一个省的企业
 * 标错。把本批出现过的城市列出来，用户能自己发现「济南」出现在「江苏」这批里——
 * 这比一句「请注意跨省」有用，因为它给的是可核对的事实。
 *
 * <p>必填列是否齐备由父视图据 `modelValue` 判定，本组件只负责采集映射与提示，
 * 不偷偷替用户补一个默认值——「下一步」必须真的被禁用。
 */
interface SystemField {
  key: string
  label: string
  required: boolean
}

/** 一条建议（与后端 `FieldMappingSuggestionVO.Suggestion` 同形）。 */
interface Suggestion {
  sourceColumn: string
  targetField: string
  matchType: string
  confidence: number | null
  reason: string
}

const props = withDefaults(
  defineProps<{
    fields: SystemField[]
    modelValue: Record<string, string>
    initialHeaders?: string[]
    suggestions?: Suggestion[]
    unrecognized?: string[]
    modelReason?: string
    suggesting?: boolean
    /** 企业所在省份（31 省简称之一）；建档必填 */
    province?: string
    /** 本批出现过的城市，用于核对「是否混省」；空数组表示文件里没认出城市列 */
    cities?: string[]
  }>(),
  {
    initialHeaders: () => [],
    suggestions: () => [],
    unrecognized: () => [],
    modelReason: '',
    suggesting: false,
    province: '',
    cities: () => [],
  },
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: Record<string, string>): void
  (e: 'update:province', value: string): void
  (e: 'suggest'): void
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

/**
 * 已采纳的建议：按系统列展示「从哪一列来、凭什么」。
 *
 * <p>只列 `完全匹配 / 语义匹配`：`待确认` 的条目放到下面的「仍需人工确认」里，
 * 与「表头没识别出来」并列——两者对用户的意义相同（都得自己选），
 * 分成两处只会让人以为其中一处已经处理过了。
 */
const adopted = computed(() => props.suggestions.filter((item) => item.matchType !== '待确认'))
const pending = computed(() => props.suggestions.filter((item) => item.matchType === '待确认'))

function labelOf(targetField: string): string {
  return props.fields.find((field) => field.key === targetField)?.label ?? targetField
}

function confidenceText(item: Suggestion): string {
  return item.confidence === null || item.confidence === undefined
    ? '—'
    : `${Math.round(item.confidence * 100)}%`
}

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

function onProvince(event: Event): void {
  emit('update:province', (event.target as HTMLSelectElement).value)
}
</script>

<template>
  <div class="mapping-panel">
    <div class="suggest-bar">
      <p class="hint">
        点「智能识别表头」由系统读文件表头给出建议（表头别名优先，剩余交给模型做语义匹配）；
        建议只是建议，确认前可随时改。也可以手动登记表头再逐项选择。
      </p>
      <button
        type="button"
        class="btn-suggest"
        :disabled="suggesting"
        @click="emit('suggest')"
      >
        {{ suggesting ? '识别中…' : '智能识别表头' }}
      </button>
    </div>

    <p v-if="modelReason" class="model-note">{{ modelReason }}</p>

    <section class="province-box">
      <div class="province-row">
        <label class="province-label" for="enterprise-province">
          企业所在省份
          <span class="required-mark">必填</span>
        </label>
        <select
          id="enterprise-province"
          class="province-select"
          data-field="enterpriseProvince"
          :value="province"
          @change="onProvince"
        >
          <option value="">请选择省份</option>
          <option v-for="item in PROVINCES" :key="item" :value="item">{{ item }}</option>
        </select>
      </div>
      <p class="province-hint">
        库里没有的企业会按「省份 + 城市」自动建档，省份是整批一个值。
      </p>
      <p v-if="cities.length" class="city-note">
        本批 {{ cities.length }} 个城市：{{ cities.join('、') }}；这些企业将全部记为「{{ province || '（尚未选择）' }}」。若出现其他省份的城市，请分批导入。
      </p>
      <p v-else class="city-note muted">
        未能从文件中识别出城市列，无法核对本批城市。
      </p>
    </section>

    <section v-if="adopted.length" class="suggest-box">
      <h4 class="box-title">系统给出的对应关系（{{ adopted.length }} 条）</h4>
      <ul class="suggest-list">
        <li v-for="item in adopted" :key="item.sourceColumn" :data-header="item.sourceColumn">
          <span class="from">{{ item.sourceColumn }}</span>
          <span class="arrow">→</span>
          <span class="to">{{ labelOf(item.targetField) }}</span>
          <span class="tag">{{ item.matchType }}</span>
          <span class="conf">{{ confidenceText(item) }}</span>
          <span v-if="item.reason" class="why">{{ item.reason }}</span>
        </li>
      </ul>
    </section>

    <p v-if="pending.length || unrecognized.length" class="need-human">
      仍需人工确认的表头：{{
        [...pending.map((item) => item.sourceColumn), ...unrecognized].join('、')
      }}（这些列不会被自动映射）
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
.mapped,
.model-note {
  margin: 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.suggest-bar {
  display: flex;
  align-items: flex-start;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.suggest-bar .hint {
  flex: 1 1 320px;
}

.btn-suggest {
  font: inherit;
  font-size: var(--ti-font-md);
  color: var(--ti-color-bg-elevated);
  background: var(--ti-color-primary);
  border: 1px solid var(--ti-color-primary);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-4);
  cursor: pointer;
  white-space: nowrap;
}

.btn-suggest:disabled {
  opacity: 0.6;
  cursor: progress;
}

.btn-suggest:focus-visible {
  outline: var(--ti-focus-ring-width) solid var(--ti-focus-ring-color);
  outline-offset: var(--ti-focus-ring-offset);
}

.model-note {
  margin-top: var(--ti-space-2);
  color: var(--ti-color-warning-text);
}

.province-box {
  margin-top: var(--ti-space-3);
  padding: var(--ti-space-3);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-hover);
}

.province-row {
  display: flex;
  align-items: center;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.province-label {
  font-size: var(--ti-font-md);
  font-weight: 600;
  color: var(--ti-color-text);
}

.required-mark {
  margin-left: var(--ti-space-1);
  font-size: var(--ti-font-xs);
  font-weight: 400;
  color: var(--ti-color-danger-text);
}

.province-select {
  min-width: 160px;
  font: inherit;
  font-size: var(--ti-font-md);
  color: var(--ti-color-text);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2);
}

.province-select:focus-visible {
  outline: var(--ti-focus-ring-width) solid var(--ti-focus-ring-color);
  outline-offset: var(--ti-focus-ring-offset);
}

.province-hint,
.city-note {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.city-note {
  color: var(--ti-color-text);
}

.city-note.muted {
  color: var(--ti-color-text-disabled);
}

.suggest-box {
  margin-top: var(--ti-space-3);
  padding: var(--ti-space-3);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-hover);
}

.box-title {
  margin: 0 0 var(--ti-space-2);
  font-size: var(--ti-font-sm);
  font-weight: 600;
  color: var(--ti-color-text);
}

.suggest-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: var(--ti-space-1);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text);
}

.suggest-list li {
  display: flex;
  align-items: baseline;
  gap: var(--ti-space-2);
  flex-wrap: wrap;
}

.suggest-list .arrow {
  color: var(--ti-color-text-disabled);
}

.suggest-list .tag {
  font-size: var(--ti-font-xs);
  color: var(--ti-color-primary);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: 0 var(--ti-space-1);
}

.suggest-list .conf {
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-secondary);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.suggest-list .why {
  flex: 1 1 200px;
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-secondary);
}

.need-human {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-warning-text);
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
  color: var(--ti-color-primary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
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
