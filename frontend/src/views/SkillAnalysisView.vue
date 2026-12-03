<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { getCooccurrence, getShortageTags } from '@/api/skills'
import type { PageParams, PageResult } from '@/api/request'
import { useAsync } from '@/composables/useAsync'
import type { CooccurrenceVO, UnmappedTagVO } from '@/types/api.generated'

/**
 * 技能关联分析（tasks 6.8.2 / SCN-04 / REQ-17 / AC-22、AC-58 / D-31）。
 *
 * <p><b>只有「单个技能 → Top N 同现」，没有 N×N 矩阵。</b>后端
 * `GET /analysis/skills/{tagId}/cooccurrence` 出参是平铺的 `items`；
 * 本页也只渲染一张一维表，不构造行列堆叠的二维结构，更不循环 N 次
 * 把每个技能各查一遍拼成矩阵（D-31 已把全量矩阵移出本期）。
 *
 * <p><b>登记偏差：热度榜与趋势端点未提供。</b>`api/skills.ts` 只有共现、
 * 补抽两个真实端点，紧缺入口还复用了治理域的未映射标签分页；
 * 没有热度榜 / 趋势接口，本页不造 0 值榜单、不画空坐标轴（BI-12）。
 * 技能 id 既可以从未映射标签里选，也可以直接填写（热度标签未必未映射）。
 *
 * <p><b>支持度是比例不是百分数</b>：后端 `support = 共现帖数 ÷ 该技能帖数`
 * （0~1），显示时换算成百分数；分母为 0 时后端返回空 `items`，
 * 这里显示不可计算原因，不把空表读成「没有关联技能」。
 */
const tagId = ref('')
const topN = ref(10)
const tagOptions = useAsync<PageResult<UnmappedTagVO>, PageParams>((signal, params) =>
  getShortageTags(params ?? {}, signal),
)
const co = useAsync<CooccurrenceVO>((signal) =>
  getCooccurrence(tagId.value, { topN: topN.value }, signal),
)
// 顶层 ref 才能在模板里自动解包；直接写 co.state.loading 取到的是 ref 对象
const tagState = tagOptions.state
const state = co.state
const isUncomputable = co.isUncomputable
const queried = ref(false)

const items = computed(() => state.value.data?.items ?? [])
const noSample = computed(
  () =>
    queried.value &&
    !state.value.loading &&
    !state.value.error &&
    state.value.data !== null &&
    items.value.length === 0 &&
    Boolean(tagId.value),
)

function supportText(value: number): string {
  // 后端是 0~1 的比例；兼容已经写成百分数的上游，避免再乘一次
  const percent = value <= 1 ? value * 100 : value
  return `${Number(percent.toFixed(1))}%`
}

function selectTag(event: Event): void {
  tagId.value = (event.target as HTMLSelectElement).value
}

async function runAnalysis(): Promise<void> {
  if (!tagId.value.trim()) return
  tagId.value = tagId.value.trim()
  queried.value = true
  await co.run()
  if (co.state.value.data && co.state.value.data.items.length === 0) {
    // 分母为 0 不是「没有关联」，显式登记原因，不渲染空表冒充结论
    co.setReason('该技能当期没有出现过的岗位，支持度分母为零，不可计算')
  }
}

onMounted(() => {
  void tagOptions.run({ page: 1, size: 100 })
})
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">技能分析</h2>
      <p class="subtitle">
        关联分析限定为单技能 Top N 同现，给出共现次数与支持度；不输出全量共现矩阵（D-31）。
      </p>
    </header>

    <section class="notice" aria-label="端点与口径登记">
      <p class="hint">
        登记偏差：后端未提供技能热度榜与趋势端点，本页不造 0 值榜单；紧缺入口复用治理域
        <code>GET /governance/tags/unmapped</code>。本页不显示紧缺指数与紧缺等级（D-23）。
      </p>
    </section>

    <section class="panel">
      <div class="filters">
        <label class="field">
          从未映射标签选择
          <select class="control" :value="tagId" @change="selectTag">
            <option value="">— 手动填写 —</option>
            <option v-for="tag in tagState.data?.list ?? []" :key="tag.id" :value="tag.id">
              {{ tag.name }}（引用 {{ tag.postCount }}）
            </option>
          </select>
        </label>
        <label class="field">
          技能标签 id
          <input v-model="tagId" class="control" type="text" placeholder="例如 1024" />
        </label>
        <label class="field">
          Top N
          <input v-model.number="topN" class="control" type="number" min="1" />
        </label>
        <button type="button" class="btn-primary" :disabled="!tagId.trim()" @click="runAnalysis">
          查询同现
        </button>
      </div>

      <p v-if="state.error" class="error-note">
        同现加载失败：{{ state.error }}
        <button type="button" class="btn-link" @click="runAnalysis">重试</button>
      </p>
      <p v-else-if="state.loading" class="state-note">正在加载…</p>
      <p v-else-if="noSample || isUncomputable()" class="uncomputable" role="status">
        <span class="mark" aria-hidden="true">!</span>
        {{ state.reason || '该技能当期没有共现样本，支持度不可计算' }}
      </p>
      <p v-else-if="items.length === 0" class="state-note">请选择技能标签并发起查询</p>
      <div v-else class="table-wrap">
        <p class="result-head">
          技能 <strong>{{ tagId }}</strong> 的 Top {{ items.length }} 同现技能（共现次数 / 支持度）
        </p>
        <table>
          <thead>
            <tr>
              <th scope="col">序</th>
              <th scope="col">同现技能</th>
              <th scope="col">标签 id</th>
              <th scope="col">共现次数</th>
              <th scope="col">支持度</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(item, index) in items" :key="item.tagId">
              <td>{{ index + 1 }}</td>
              <td>{{ item.name }}</td>
              <td>{{ item.tagId }}</td>
              <td>{{ item.count }}</td>
              <td>{{ supportText(item.support) }}</td>
            </tr>
          </tbody>
        </table>
        <p class="hint">
          只输出当前这一个技能的 Top N 平铺列表；不存在按行 × 列堆叠的全量共现矩阵。
          支持度 = 共现岗位数 ÷ 该技能出现过的岗位数。
        </p>
      </div>
    </section>
  </section>
</template>

<style scoped>
.page {
  max-width: var(--ti-content-max-width);
}

.head,
.notice,
.panel {
  margin-bottom: var(--ti-space-4);
}

.title {
  margin: 0;
  font-size: var(--ti-font-xl);
}

.subtitle,
.hint,
.state-note,
.result-head {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.notice,
.panel {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
}

.notice {
  border-left: 3px solid var(--ti-color-info);
}

.notice .hint {
  margin: 0;
}

.filters {
  display: flex;
  align-items: flex-end;
  gap: var(--ti-space-3);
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
.btn-primary,
.btn-link {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text);
  border-radius: var(--ti-radius-sm);
  border: 1px solid var(--ti-color-border-strong);
  background: var(--ti-color-bg-elevated);
  padding: var(--ti-space-2) var(--ti-space-3);
}

.btn-primary {
  color: var(--ti-color-text-inverse);
  background: var(--ti-color-primary);
  border-color: var(--ti-color-primary);
  cursor: pointer;
}

.btn-primary:disabled {
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-hover);
  border-color: var(--ti-color-border);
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

.table-wrap {
  margin-top: var(--ti-space-4);
  overflow-x: auto;
}

table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--ti-font-md);
}

th {
  padding: var(--ti-space-2) var(--ti-space-3);
  text-align: left;
  font-weight: 600;
  color: var(--ti-color-text-secondary);
  background: var(--ti-color-bg-hover);
}

td {
  padding: var(--ti-space-3);
  border-bottom: 1px solid var(--ti-color-border);
}

.uncomputable {
  display: flex;
  align-items: flex-start;
  gap: var(--ti-space-3);
  margin: var(--ti-space-4) 0 0;
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-info-bg);
  color: var(--ti-color-info-text);
  font-size: var(--ti-font-sm);
}

.mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 20px;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: var(--ti-color-bg-elevated);
  font-weight: 700;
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
