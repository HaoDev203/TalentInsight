<script setup lang="ts">
import { computed, ref } from 'vue'
import { executeCleaningRule } from '@/api/governance'
import { useAsync } from '@/composables/useAsync'
import UncomputableHint from '@/components/UncomputableHint.vue'
import type { CleaningExecuteResponse } from '@/types/api.generated'

/**
 * 清洗规则配置与处理前后逐字段对照（tasks 6.6.3 / REQ-07 / AC-10）。
 *
 * <p><b>对照表必须逐字段展示</b>：`diffs` 里 `changed=false` 的行同样要渲染。
 * 只列「改了哪几个」会让核对者无法确认未变更字段到底有没有被规则扫过，
 * 而 AC-10 要的正是逐字段核对。表头同时给出未变更项数量，避免被误读成漏渲染。
 *
 * <p>响应缺 `diffs` 时登记为不可计算（原因文案），不折成空数组、不显示零值对照。
 */
interface ExecuteParams {
  id: string
  rows: Record<string, string>[]
}

const ruleId = ref('')
const rowsText = ref('')
const configNote = ref('')

const exec = useAsync<CleaningExecuteResponse, ExecuteParams>((_signal, params) =>
  executeCleaningRule(params!.id, { rows: params!.rows }),
)

const state = exec.state
const isUncomputable = exec.isUncomputable

const diffs = computed(() => state.value.data?.diffs ?? [])
const unchangedCount = computed(() => diffs.value.filter((item) => !item.changed).length)
const hitCount = computed(() => state.value.data?.hitCount ?? null)
const changedCount = computed(() => state.value.data?.changedCount ?? null)

async function runRule(): Promise<void> {
  configNote.value = ''
  if (!ruleId.value.trim()) {
    configNote.value = '请先填写要执行的规则 ID'
    return
  }

  let rows: Record<string, string>[]
  try {
    const parsed: unknown = JSON.parse(rowsText.value.trim() || '[]')
    if (!Array.isArray(parsed)) {
      throw new Error('待清洗行必须是数组')
    }
    rows = parsed as Record<string, string>[]
  } catch (err) {
    configNote.value = `待清洗行不是合法 JSON 数组：${err instanceof Error ? err.message : '解析失败'}`
    return
  }

  await exec.run({ id: ruleId.value.trim(), rows })
  const data = exec.state.value.data
  if (data && !Array.isArray(data.diffs)) {
    exec.setReason('清洗规则响应缺少 diffs 逐字段对照，无法生成对照表')
  }
}
</script>

<template>
  <div class="panel">
    <h3 class="panel-title">清洗规则配置与逐字段对照</h3>
    <p class="hint">
      填写规则 ID 与待清洗行（JSON 数组）后执行一条规则；对照表列出全部字段与行，
      包含未变更字段。
    </p>

    <div class="config">
      <label class="field">
        <span class="label">规则 ID</span>
        <input v-model="ruleId" class="input" type="text" placeholder="规则 ID" />
      </label>
      <label class="field field--wide">
        <span class="label">待清洗行（JSON 数组）</span>
        <textarea
          v-model="rowsText"
          class="input"
          rows="4"
          placeholder='[{"workCity":"南京 "}]'
        />
      </label>
      <button type="button" class="btn-run" @click="runRule">执行规则</button>
    </div>

    <p v-if="configNote" class="error-note">{{ configNote }}</p>

    <p v-if="state.loading" class="state">正在执行清洗规则…</p>
    <p v-else-if="state.error" class="error-note">
      规则执行失败：{{ state.error }}
      <button type="button" class="btn-link" @click="runRule">重试</button>
    </p>
    <UncomputableHint v-else-if="isUncomputable()" :reason="state.reason" />
    <p v-else-if="!state.data || diffs.length === 0" class="state">无符合条件数据</p>
    <template v-else>
      <p class="summary">
        命中 {{ hitCount ?? '—' }} 条，变更 {{ changedCount ?? '—' }} 处；
        逐字段对照 {{ diffs.length }} 项，其中未变更 {{ unchangedCount }} 项。
      </p>
      <table class="diff-table">
        <thead>
          <tr>
            <th scope="col">行号</th>
            <th scope="col">字段</th>
            <th scope="col">处理前</th>
            <th scope="col">处理后</th>
            <th scope="col">是否变更</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="(item, index) in diffs" :key="`${item.rowIndex}-${item.field}-${index}`">
            <td>{{ item.rowIndex }}</td>
            <td>{{ item.field }}</td>
            <td>{{ item.before || '—' }}</td>
            <td>{{ item.after || '—' }}</td>
            <td>{{ item.changed ? '已变更' : '未变更' }}</td>
          </tr>
        </tbody>
      </table>
    </template>
  </div>
</template>

<style scoped>
.panel {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-sm);
  padding: var(--ti-space-4);
  margin-top: var(--ti-space-4);
}

.panel-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.hint,
.summary,
.state {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.config {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-3);
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--ti-space-1);
  min-width: 0;
}

.field--wide {
  grid-column: 1 / -1;
}

.label {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.input {
  width: 100%;
  box-sizing: border-box;
  font: inherit;
  font-size: var(--ti-font-md);
  color: var(--ti-color-text);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-3);
}

.btn-run,
.btn-link {
  font: inherit;
  border-radius: var(--ti-radius-sm);
  cursor: pointer;
}

.btn-run {
  justify-self: start;
  font-size: var(--ti-font-md);
  color: var(--ti-color-text-inverse);
  background: var(--ti-color-primary);
  border: 1px solid var(--ti-color-primary);
  padding: var(--ti-space-2) var(--ti-space-4);
}

.btn-link {
  color: var(--ti-color-primary);
  background: transparent;
  border: 0;
  padding: 0 var(--ti-space-1);
  text-decoration: underline;
}

.input:focus-visible,
.btn-run:focus-visible,
.btn-link:focus-visible {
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

.state {
  margin-top: var(--ti-space-4);
  text-align: center;
  color: var(--ti-color-text-disabled);
}

.diff-table {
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
