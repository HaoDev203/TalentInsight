<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { getCooccurrence, getShortageTags } from '@/api/skills'
import type { PageParams, PageResult } from '@/api/request'
import { useAsync } from '@/composables/useAsync'
import { useFilterStore } from '@/stores/filter'
import { useUserStore } from '@/stores/user'
import type { CooccurrenceVO, UnmappedTagVO } from '@/types/api.generated'

/**
 * 技能关联分析（tasks 6.8.2 / SCN-04 / REQ-17 / AC-58 / D-31）。
 *
 * <p><b>只有「单个技能 → Top N 同现」，没有 N×N 矩阵。</b>后端
 * `GET /analysis/skills/{tagId}/cooccurrence` 出参是平铺的 `items`；
 * 本页也只渲染一张一维表，不构造行列堆叠的二维结构（D-31）。
 *
 * <p><b>热度榜与趋势不在本页</b>（v0.43 从范围中删除）：后端没有 MET-07 热度端点，
 * `/analysis/trends` 是全局按月的、不是「某技能的趋势」。原任务书写了这两块并标过验收，
 * 但代码从未实现——现在删掉描述，而不是留着一段永远不落地的说明。
 *
 * <p><b>时间窗必填（AC-13）</b>：`from`/`to` 取自顶栏的全局筛选（默认近 12 个自然月）。
 * 曾经这里只传 `topN`，服务端 `AnalysisFilters.month` 直接抛 40001，于是每次点击都必红——
 * 而页面渲染完全正常，缺陷长期没被发现。区间不全时按钮直接禁用，不发注定失败的请求。
 *
 * <p><b>下拉列表的 403 必须显示出来</b>：入口复用治理域 `GET /governance/tags/unmapped`
 * （只有数据分析员与专业负责人可读，教师按 OI-18 待裁定默认拒绝）。原来只渲染共现请求的
 * error，下拉失败时用户只看到一个空下拉框，会以为「没有可选的标签」。
 *
 * <p><b>支持度是比例不是百分数</b>：后端 `support = 共现帖数 ÷ 该技能同区间帖数`（0~1），
 * 且分子分母同窗口；分母为 0 时后端返回空 `items`，这里显示不可计算原因，不把空表读成
 * 「没有关联技能」。
 */
const filter = useFilterStore()
const user = useUserStore()
const isTeacher = computed(() => user.hasRole('TEACHER'))

const tagId = ref('')
const topN = ref(10)

/** 顶栏区间 → 后端口径 `yyyy-MM`；任一端为空即视为未选窗口（不是「全部时间」）。 */
const from = computed(() => (filter.state.startDate ?? '').slice(0, 7))
const to = computed(() => (filter.state.endDate ?? '').slice(0, 7))
const hasWindow = computed(() => Boolean(from.value && to.value))

const tagOptions = useAsync<PageResult<UnmappedTagVO>, PageParams>((signal, params) =>
  getShortageTags(params ?? {}, signal),
)
const co = useAsync<CooccurrenceVO>((signal) =>
  getCooccurrence(tagId.value, { topN: topN.value, from: from.value, to: to.value }, signal),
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

/**
 * 结果标题里的技能标识：下拉里能查到名字就用名字，查不到（手填 id）就退回 id。
 *
 * <p>后端只回共现方，不回被查技能本身的名字；下拉数据来自未映射标签页，
 * 最多返回一页（默认 20 条），所以手填的 id 不一定在列表里——找不到时不能伪造名字。
 */
const selectedTagLabel = computed(() => {
  const id = tagId.value.trim()
  if (!id) return ''
  const hit = (tagState.value.data?.list ?? []).find((tag) => String(tag.id) === id)
  return hit ? `${hit.name}（id ${id}）` : `id ${id}`
})

function supportText(value: number): string {
  // 后端是 0~1 的比例；兼容已经写成百分数的上游，避免再乘一次
  const percent = value <= 1 ? value * 100 : value
  return `${Number(percent.toFixed(1))}%`
}

function selectTag(event: Event): void {
  tagId.value = (event.target as HTMLSelectElement).value
}

async function runAnalysis(): Promise<void> {
  if (!tagId.value.trim() || !hasWindow.value) return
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

    <section class="notice" aria-label="口径登记">
      <p class="hint">
        关联分析限定为单技能 Top N 同现，<strong>时间窗取顶栏区间</strong>（AC-13：起止月份必填，留空不是查全部）；
        技能标签入口复用治理域 <code>GET /governance/tags/unmapped</code>。本页不显示紧缺指数与紧缺等级（D-23）。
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
          <input v-model="tagId" class="control" type="text" placeholder="例如 44" />
        </label>
        <label class="field">
          Top N
          <input v-model.number="topN" class="control" type="number" min="1" />
        </label>
        <button
          type="button"
          class="btn-primary"
          :disabled="!tagId.trim() || !hasWindow"
          @click="runAnalysis"
        >
          查询同现
        </button>
      </div>

      <!-- 下拉失败必须可见：原来只渲染共现请求的 error，教师与负责人只看到一个空下拉框 -->
      <p v-if="tagState.error" class="notice-inline" role="status">
        <span class="mark" aria-hidden="true">!</span>
        <span>
          未映射标签列表不可用（{{ tagState.error }}）。
          <template v-if="isTeacher">
            紧缺/标签清单按 OI-18「教师能否查看紧缺结果」待裁定，当前默认不允许；
          </template>
          也可以直接填写技能标签 id 后查询。
        </span>
      </p>

      <p v-if="!hasWindow" class="notice-inline" role="status">
        <span class="mark" aria-hidden="true">!</span>
        请先在顶栏选择起止月份：时间窗必填（AC-13），留空不是查全部，而是直接报参数错误。
      </p>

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
          技能 <strong>{{ selectedTagLabel }}</strong> 的 Top {{ items.length }} 同现技能（共现次数 / 支持度）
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

.notice-inline {
  display: flex;
  align-items: flex-start;
  gap: var(--ti-space-3);
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-2) var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-warning-bg);
  color: var(--ti-color-warning-text);
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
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
