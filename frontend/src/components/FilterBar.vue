<script setup lang="ts">
import { computed, reactive, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

/**
 * 五维筛选栏（tasks 6.2.1，REQ-10 / AC-13 / NFR-07）。
 *
 * <p><b>时间窗必选，但不再是空值。</b>不提供「全部时间」这个选项——它会让用户以为看到的
 * 是默认视图，实际却是全量扫描，趋势与紧缺结论都会失真（NFR-07）。默认区间由调用方的
 * 筛选态给出（`stores/filter.ts` 的「近 12 个自然月」，对齐 AC-13），用户进来就有数可看；
 * 起止任一被清空则禁用「查询」并给出文字提示，而不是靠按钮颜色暗示。
 * 「重置」回到本组件挂载时的初始筛选（即默认区间 + 不限），不会退回空时间窗。
 *
 * <p><b>URL 可分享。</b>筛选项写进 query（`router.replace`），初始化时从 `route.query` 读回，
 * 这样同事之间复制地址就能复现同一份筛选，不必口头同步五个下拉。
 *
 * <p><b>登记偏差。</b>`types/index.ts` 的共享 `FilterState` 只有时间/区域/topN 四字段，
 * 本轮不允许改 `types`，故组件内定义同名的五维 `FilterState`（多企业/岗位/技能三项，
 * 且与原类型结构兼容：新增字段可选）。页面把 store 的四字段对象直接传进来也是合法的。
 *
 * <p>`startDate/endDate` 沿用共享 `FilterState` 的 `YYYY-MM-DD`；分析域接口的
 * `from/to` 要 `YYYY-MM`（见 `api/query.ts`），转换由页面在调用接口时完成，组件不改口径。
 */
interface FilterState {
  startDate: string | null
  endDate: string | null
  /** 区域维度本期不做（tasks 5.1.3 P-84）：字段保留只为兼容既有调用方，恒为 null。 */
  regionCode?: string | null
  topN: number
  enterpriseId?: string | null
  positionId?: string | null
  tagId?: string | null
}

interface Option {
  value: string
  label: string
}

const props = defineProps<{
  modelValue: FilterState
  enterpriseOptions?: Option[]
  positionOptions?: Option[]
  tagOptions?: Option[]
  /**
   * 企业组不可用的原因（非空即置灰）。
   *
   * <p>教师的数据范围是「校内明细 + 校外聚合」，按企业筛会定位到具体校外企业（BI-08），
   * 后端因此不返回企业选项。**必须把原因显示出来**：空下拉与「库里没有企业」在界面上
   * 完全同形，只置灰不解释，用户只会得出「数据没导进来」这个错误结论。
   */
  enterpriseHint?: string | null
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: FilterState): void
  (e: 'change', value: FilterState): void
}>()

const route = useRoute()
const router = useRouter()

/** URL 上的五个键；与页面其它 query 参数互不覆盖。`region` 已随区域维度下线（P-84）。 */
const FILTER_KEYS = ['enterprise', 'position', 'tag', 'from', 'to'] as const

function queryValue(value: unknown): string | null {
  if (typeof value === 'string') {
    return value || null
  }
  if (Array.isArray(value) && typeof value[0] === 'string') {
    return value[0] || null
  }
  return null
}

/** URL 里出现任一筛选键就认为这次是从分享地址进来的，五个键一律以 URL 为准。 */
function readInitial(): FilterState {
  const q = route.query
  if (!FILTER_KEYS.some((key) => key in q)) {
    return { ...props.modelValue }
  }
  return {
    ...props.modelValue,
    startDate: queryValue(q.from),
    endDate: queryValue(q.to),
    regionCode: null,
    enterpriseId: queryValue(q.enterprise),
    positionId: queryValue(q.position),
    tagId: queryValue(q.tag),
  }
}

const draft = reactive<FilterState>(readInitial())

/**
 * 挂载时的初始筛选快照：`重置` 回到它，而不是把时间窗清成空值。
 * 清空时间窗会让整页退回「请先选择时间范围」的提示态，用户得重新想一个区间，
 * 与「重置 = 回到默认视图」的预期相反。
 */
const initialModel = { ...props.modelValue }

const enterpriseOptions = computed(() => props.enterpriseOptions ?? [])
const positionOptions = computed(() => props.positionOptions ?? [])
const tagOptions = computed(() => props.tagOptions ?? [])

/** 时间窗必选：起止都要有值，且没有「全部时间」这一档。 */
const timeChosen = computed(() => Boolean(draft.startDate && draft.endDate))

function snapshot(): FilterState {
  return { ...draft }
}

/** 只写非空值，空值对应的键从 query 里去掉，分享出去的地址不携带一串空参数。 */
function writeUrl(): void {
  const query: Record<string, string> = {}
  for (const [key, value] of Object.entries(route.query)) {
    if (!(FILTER_KEYS as readonly string[]).includes(key)) {
      const v = queryValue(value)
      if (v !== null) {
        query[key] = v
      }
    }
  }
  const put = (key: string, value: string | null | undefined): void => {
    if (value) {
      query[key] = value
    }
  }
  put('enterprise', draft.enterpriseId)
  put('position', draft.positionId)
  put('tag', draft.tagId)
  put('from', draft.startDate)
  put('to', draft.endDate)
  void router.replace({ query })
}

/** 每次改动都同步 v-model 与 URL；`change` 只在点「查询」时发，供页面触发取数。 */
function onFieldChange(): void {
  emit('update:modelValue', snapshot())
  writeUrl()
}

function submit(): void {
  if (!timeChosen.value) {
    return
  }
  const next = snapshot()
  emit('update:modelValue', next)
  emit('change', next)
  writeUrl()
}

function reset(): void {
  Object.assign(draft, {
    startDate: initialModel.startDate ?? null,
    endDate: initialModel.endDate ?? null,
    regionCode: null,
    enterpriseId: null,
    positionId: null,
    tagId: null,
    topN: initialModel.topN,
  })
  onFieldChange()
}
// 父组件（跨页 store）改了筛选态时同步回本地草稿，不反向 emit，避免循环
watch(
  () => props.modelValue,
  (next) => {
    const changed = (Object.keys(next) as (keyof FilterState)[]).some(
      (key) => draft[key] !== next[key],
    )
    if (changed) {
      Object.assign(draft, { enterpriseId: null, positionId: null, tagId: null }, next)
    }
  },
  { deep: true },
)
</script>

<template>
  <div class="filter-bar">
    <span class="kicker" aria-hidden="true">
      <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round">
        <path d="M2 3h12l-4.6 5.3V13l-2.8 1.3V8.3L2 3Z" />
      </svg>
      筛选条件
    </span>

    <div class="grid">
      <label class="field">
        <span class="field-label">企业</span>
        <select
          v-model="draft.enterpriseId"
          :disabled="Boolean(enterpriseHint)"
          @change="onFieldChange"
        >
          <option :value="null">不限</option>
          <option v-for="opt in enterpriseOptions" :key="opt.value" :value="opt.value">
            {{ opt.label }}
          </option>
        </select>
        <span v-if="enterpriseHint" class="field-note">{{ enterpriseHint }}</span>
      </label>

      <label class="field">
        <span class="field-label">岗位</span>
        <select v-model="draft.positionId" @change="onFieldChange">
          <option :value="null">不限</option>
          <option v-for="opt in positionOptions" :key="opt.value" :value="opt.value">
            {{ opt.label }}
          </option>
        </select>
      </label>

      <label class="field">
        <span class="field-label">技能</span>
        <select v-model="draft.tagId" @change="onFieldChange">
          <option :value="null">不限</option>
          <option v-for="opt in tagOptions" :key="opt.value" :value="opt.value">
            {{ opt.label }}
          </option>
        </select>
      </label>

      <div class="field field--time">
        <span class="field-label">时间范围 <span class="required">必选</span></span>
        <div class="range">
          <input v-model="draft.startDate" type="date" aria-label="开始日期" @change="onFieldChange" />
          <span class="sep" aria-hidden="true">至</span>
          <input v-model="draft.endDate" type="date" aria-label="结束日期" @change="onFieldChange" />
        </div>
      </div>
    </div>

    <div class="actions">
      <p v-if="!timeChosen" class="hint" role="status">
        <span class="hint-mark" aria-hidden="true">!</span>请先选择时间范围
      </p>
      <button class="btn-reset" type="button" @click="reset">重置</button>
      <button class="btn-query" type="button" :disabled="!timeChosen" @click="submit">查询</button>
    </div>
  </div>
</template>

<style scoped>
/*
 * 筛选条（2026-12-08 风格对齐）：参考图里是一行紧凑的筛选控件，不是一张独立大卡。
 * 左侧一枚漏斗 kicker 交代这一行是什么，中间五维字段，右侧两个动作，
 * 组间距大于组内间距，去掉原来上下的分隔线与大 padding。
 * 原生 select / date 保持原生可访问性，只统一高度、描边与圆角。
 */
.filter-bar {
  display: flex;
  align-items: flex-end;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
  padding: var(--ti-space-2) var(--ti-space-3);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-sm);
}

.kicker {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-1);
  height: var(--ti-control-height);
  flex: 0 0 auto;
  padding-right: var(--ti-space-3);
  border-right: 1px solid var(--ti-color-border);
  font-size: var(--ti-font-sm);
  font-weight: 600;
  color: var(--ti-color-text-secondary);
  white-space: nowrap;
}

.kicker svg {
  width: 13px;
  height: 13px;
  color: var(--ti-color-primary);
}

.grid {
  display: flex;
  flex: 1 1 auto;
  flex-wrap: wrap;
  gap: var(--ti-space-2) var(--ti-space-3);
  min-width: 0;
}

.field {
  display: flex;
  flex-direction: column;
  gap: 4px;
  flex: 1 1 132px;
  min-width: 120px;
}

/* 时间范围一格塞两个日期框：按 132px 的单列宽算，每个只有 60px，
   「2026-01-01」会被裁成「2026/01/0」。让它占两倍宽。 */
.field--time {
  flex: 2 1 260px;
}

.field-label {
  font-size: var(--ti-font-xs);
  font-weight: 600;
  color: var(--ti-color-text-secondary);
  white-space: nowrap;
}

.required {
  font-size: var(--ti-font-xs);
  font-weight: 400;
  color: var(--ti-color-danger-text);
}

/* 不可用的原因：小字、可换行，不抢标签的视觉重量，但必须看得见 */
.field-note {
  font-size: var(--ti-font-xs);
  line-height: 1.4;
  color: var(--ti-color-text-secondary);
}

.field select:disabled {
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-hover);
  cursor: not-allowed;
}

.field select,
.field input[type='date'] {
  width: 100%;
  height: var(--ti-control-height);
  padding: 0 var(--ti-space-2);
  font: inherit;
  font-size: var(--ti-font-md);
  color: var(--ti-color-text);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--el-border-radius-base);
  transition: border-color var(--ti-motion-fast) ease;
}

.field select:hover,
.field input[type='date']:hover {
  border-color: var(--ti-color-primary-light);
}

.field select:focus,
.field input[type='date']:focus {
  border-color: var(--ti-color-primary);
  /* 焦点环由全局 :focus-visible 统一给，这里只把边框点亮，避免双层描边叠在一起 */
  outline-offset: 1px;
}

.range {
  display: flex;
  align-items: center;
  gap: 6px;
}

.range input[type='date'] {
  flex: 1 1 0;
  min-width: 0;
  padding: 0 6px;
  font-size: var(--ti-font-sm);
}

.sep {
  flex: 0 0 auto;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-disabled);
}

.actions {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  margin-left: auto;
}

/* 提示是文字 + 符号双通道，不只靠禁用态的颜色 */
.hint {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0 var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-warning-text);
  white-space: nowrap;
}

.hint-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 16px;
  height: 16px;
  border-radius: 50%;
  background: var(--ti-color-warning-bg);
  font-weight: 700;
}

/* 重要性金字塔：主操作实心，重置为文本按钮 */
.btn-query,
.btn-reset {
  font: inherit;
  font-size: var(--ti-font-md);
  font-weight: 600;
  height: var(--ti-control-height);
  padding: 0 var(--ti-space-4);
  border-radius: var(--el-border-radius-base);
  cursor: pointer;
  white-space: nowrap;
  transition:
    background var(--ti-motion-fast) ease,
    border-color var(--ti-motion-fast) ease,
    color var(--ti-motion-fast) ease,
    box-shadow var(--ti-motion-fast) ease,
    transform var(--ti-motion-fast) ease;
}

.btn-query {
  color: var(--ti-color-text-inverse);
  background: var(--ti-color-primary);
  border: 1px solid transparent;
  box-shadow: var(--ti-shadow-brand);
}

.btn-query:hover:not(:disabled) {
  background: var(--ti-color-primary-hover);
}

.btn-query:active:not(:disabled) {
  background: var(--ti-color-primary-active);
  transform: translateY(1px);
}

.btn-query:disabled {
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-hover);
  border-color: var(--ti-color-border);
  box-shadow: none;
  cursor: not-allowed;
}

.btn-reset {
  color: var(--ti-color-text-secondary);
  background: transparent;
  border: 1px solid transparent;
}

.btn-reset:hover {
  background: var(--ti-color-bg-hover);
  color: var(--ti-color-text);
}

@media (max-width: 760px) {
  .kicker {
    border-right: 0;
    padding-right: 0;
  }

  .actions {
    margin-left: 0;
  }
}
</style>
