<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { getCooccurrence, getShortageTags } from '@/api/skills'
import type { PageParams, PageResult } from '@/api/request'
import { useAsync } from '@/composables/useAsync'
import { useUserStore } from '@/stores/user'
import type { CooccurrenceVO, UnmappedTagVO } from '@/types/api.generated'

/**
 * 紧缺分析（tasks 6.8.5 / SCN-03、SCN-04 / REQ-38 / AC-46 / D-32）。
 *
 * <p><b>紧缺 = 课程覆盖缺口，不是「招聘人数多」</b>（D-32）：入口数据复用治理域的
 * 未映射外部标签分页（`api/skills.ts` 不另发一次 axios，也不拼不存在的
 * `/analysis/tags/unmapped`）。页面不显示紧缺指数、不设状态分级（D-23）。
 *
 * <p><b>教师隐藏可唯一定位校外企业的字段（spec 4.3 / BI-08、Phase 6 检查点）。</b>
 * 企业名称、企业标识、原文链接 / 帖子链接都属于「校外明细」，教师只见聚合。
 * `visibleDetail()` 在下钻明细里按角色过滤这些键；同时后端
 * `UnmappedTagVO` 结构上就没有下发这类字段，本页也不拼接任何原文直链。
 * <b>这段判断只是界面可见性，不是安全边界</b>：真正的裁决在网关鉴权与服务端
 * 数据范围校验（plan 7.1），把前端隐藏当边界会漏掉改一行 JS 就能看到的请求。
 *
 * <p><b>数据未维护不等于不缺课</b>：空列表给出原因文案，不输出「空清单」冒充结论。
 */
const user = useUserStore()
const isTeacher = computed(() => user.hasRole('TEACHER'))

/** 可唯一定位到某校外企业或某条校外发布帖的字段（spec 4.3 判定口径）。 */
const EXTERNAL_IDENTITY_KEYS = new Set([
  'enterpriseName',
  'enterpriseId',
  'companyName',
  'originUrl',
  'postUrl',
  'postId',
])

const activeTagId = ref('')

const tagsAsync = useAsync<PageResult<UnmappedTagVO>, PageParams>((signal, params) =>
  getShortageTags(params ?? {}, signal),
)
const co = useAsync<CooccurrenceVO>((signal) =>
  getCooccurrence(activeTagId.value, { topN: 10 }, signal),
)
// 顶层 ref 才能在模板里自动解包；直接写 tagsAsync.state.loading 取到的是 ref 对象
const tagState = tagsAsync.state
const coState = co.state

const sortedTags = computed<UnmappedTagVO[]>(() =>
  [...(tagState.value.data?.list ?? [])].sort(
    (a, b) => b.postCount - a.postCount || a.id.localeCompare(b.id, 'zh-CN'),
  ),
)
const activeTag = computed<UnmappedTagVO | null>(
  () => sortedTags.value.find((tag) => tag.id === activeTagId.value) ?? null,
)
const coItems = computed(() => coState.value.data?.items ?? [])

const DETAIL_LABELS: Record<string, string> = {
  id: '标签 id',
  name: '标签名称',
  category: '分类',
  postCount: '引用岗位数',
  enterpriseName: '企业名称',
  enterpriseId: '企业标识',
  companyName: '企业名称',
  originUrl: '原文链接',
  postUrl: '帖子链接',
  postId: '帖子 id',
}

/** 下钻明细：标签本身的聚合字段 + 上游 VO 可能扩展出来的字段。 */
const detailEntries = computed<[string, unknown][]>(() => {
  const tag = activeTag.value
  if (!tag) return []
  const entries: [string, unknown][] = [
    ['name', tag.name],
    ['id', tag.id],
    ['category', tag.category || '未分类'],
    ['postCount', tag.postCount],
    ['cooccurrenceCount', coItems.value.length],
  ]
  for (const [key, value] of Object.entries(tag as unknown as Record<string, unknown>)) {
    if (!['id', 'name', 'category', 'postCount'].includes(key)) {
      entries.push([key, value])
    }
  }
  return entries
})

/** 教师视图下不渲染任何可唯一定位校外企业 / 发布帖的字段值。 */
function visibleDetail(entries: [string, unknown][]): [string, unknown][] {
  return isTeacher.value ? entries.filter(([key]) => !EXTERNAL_IDENTITY_KEYS.has(key)) : entries
}

function detailLabel(key: string): string {
  return DETAIL_LABELS[key] ?? (key === 'cooccurrenceCount' ? '同现技能数' : key)
}

function supportText(value: number): string {
  const percent = value <= 1 ? value * 100 : value
  return `${Number(percent.toFixed(1))}%`
}

async function load(): Promise<void> {
  await tagsAsync.run({ page: 1, size: 100 })
}

async function drill(tag: UnmappedTagVO): Promise<void> {
  activeTagId.value = tag.id
  await co.run()
}

onMounted(() => {
  void load()
})
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">紧缺分析</h2>
      <p class="subtitle">
        紧缺口径 = 课程覆盖缺口（D-32），入口为未映射外部标签及其引用频次；无紧缺指数、无状态分级（D-23）。
      </p>
    </header>

    <section class="panel">
      <header class="panel-head">
        <h3 class="card-title">紧缺标签（按引用频次降序）</h3>
        <button type="button" class="btn-outline" @click="load()">刷新列表</button>
      </header>

      <p v-if="tagState.error" class="error-note">
        紧缺标签加载失败：{{ tagState.error }}
        <button type="button" class="btn-link" @click="load()">重试</button>
      </p>
      <p v-else-if="tagState.loading" class="state-note">正在加载…</p>
      <!-- 空列表是「依据不足」，不能画成一张空表读成「不缺课」 -->
      <p v-else-if="sortedTags.length === 0" class="insufficient" role="status">
        课程技能标签基线未维护（OI-13），或筛选范围内没有可归纳的紧缺标签输入。
        本次没有产出紧缺清单，不能据此得出本校不缺课的结论。
      </p>
      <ul v-else class="rows">
        <li v-for="tag in sortedTags" :key="tag.id" class="row">
          <button type="button" class="btn-drill" :aria-pressed="activeTagId === tag.id" @click="drill(tag)">
            {{ tag.name }}
          </button>
          <span class="meta">{{ tag.category || '未分类' }} · 引用 {{ tag.postCount }}</span>
        </li>
      </ul>
    </section>

    <section v-if="activeTag" class="drill" aria-label="技能与原文下钻">
      <h3 class="card-title">下钻：{{ activeTag.name }}</h3>
      <p class="hint">下钻只展示可回溯的聚合依据，以及单技能 Top N 同现（D-31）。</p>

      <ul class="detail">
        <li v-for="[key, value] in visibleDetail(detailEntries)" :key="key">
          <span class="detail-key">{{ detailLabel(key) }}</span>
          <span class="detail-value">{{ value }}</span>
        </li>
      </ul>

      <!-- 教师视图：不渲染原文线索区（可唯一定位校外发布帖的字段）。
           注意：这是界面可见性控制，不是安全边界——真正的边界在网关鉴权与
           服务端数据范围校验（plan 7.1 / BI-08）。 -->
      <div v-if="!isTeacher" class="origin">
        <h4 class="sub-title">原文线索</h4>
        <p class="hint">
          登记偏差：紧缺列表出参（<code>UnmappedTagVO</code>）不含 <code>originUrl</code> /
          <code>postId</code>，没有端点可下钻到逐条发布帖；本页不拼接原文直链、不伪造出处。
        </p>
      </div>
      <p v-else class="boundary" role="status">
        教师视图：不展示企业名称、企业标识、原文链接 / 帖子链接等可唯一定位校外企业或发布帖的字段。
        此为界面可见性控制，<strong>不是安全边界</strong>；真正的裁决在网关鉴权与服务端数据范围校验（plan 7.1 / BI-08）。
      </p>

      <p v-if="coState.error" class="error-note">同现加载失败：{{ coState.error }}</p>
      <p v-else-if="coState.loading" class="state-note">正在加载同现技能…</p>
      <p v-else-if="coItems.length === 0" class="hint">
        该标签当期没有可计算的支持度样本（分母为零），不输出 0% 冒充结论。
      </p>
      <table v-else>
        <thead>
          <tr>
            <th scope="col">同现技能</th>
            <th scope="col">共现次数</th>
            <th scope="col">支持度</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="item in coItems" :key="item.tagId">
            <td>{{ item.name }}</td>
            <td>{{ item.count }}</td>
            <td>{{ supportText(item.support) }}</td>
          </tr>
        </tbody>
      </table>
    </section>
  </section>
</template>

<style scoped>
.page {
  max-width: var(--ti-content-max-width);
}

.head,
.panel,
.drill {
  margin-bottom: var(--ti-space-4);
}

.title {
  margin: 0;
  font-size: var(--ti-font-xl);
}

.subtitle,
.hint,
.state-note,
.meta {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.card-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.sub-title {
  margin: 0;
  font-size: var(--ti-font-md);
}

.panel,
.drill {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
}

.panel-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
  margin-bottom: var(--ti-space-3);
}

.rows,
.detail {
  list-style: none;
  margin: 0;
  padding: 0;
}

.row {
  display: flex;
  align-items: center;
  gap: var(--ti-space-3);
  padding: var(--ti-space-2) 0;
  border-top: 1px solid var(--ti-color-border);
}

.btn-drill {
  font: inherit;
  font-size: var(--ti-font-md);
  color: var(--ti-color-primary);
  background: transparent;
  border: 0;
  padding: 0;
  text-decoration: underline;
  cursor: pointer;
}

.btn-drill[aria-pressed='true'] {
  font-weight: 600;
}

.meta {
  margin: 0;
}

.detail {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: var(--ti-space-2) var(--ti-space-4);
  margin-top: var(--ti-space-3);
}

.detail li {
  display: flex;
  gap: var(--ti-space-2);
  font-size: var(--ti-font-sm);
}

.detail-key {
  color: var(--ti-color-text-secondary);
  min-width: 88px;
}

.detail-value {
  font-weight: 600;
}

.origin {
  margin-top: var(--ti-space-4);
  padding: var(--ti-space-3);
  background: var(--ti-color-bg-hover);
  border-radius: var(--ti-radius-sm);
}

.boundary {
  margin: var(--ti-space-4) 0 0;
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-info-bg);
  color: var(--ti-color-info-text);
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
}

.insufficient {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-warning-bg);
  color: var(--ti-color-warning-text);
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
}

table {
  width: 100%;
  margin-top: var(--ti-space-3);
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
  padding: var(--ti-space-2) var(--ti-space-3);
  border-bottom: 1px solid var(--ti-color-border);
}

.btn-outline,
.btn-link {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text);
  border-radius: var(--ti-radius-sm);
  border: 1px solid var(--ti-color-border-strong);
  background: var(--ti-color-bg-elevated);
  padding: var(--ti-space-2) var(--ti-space-3);
  cursor: pointer;
}

.btn-link {
  color: var(--ti-color-primary);
  border: 0;
  background: transparent;
  padding: 0 var(--ti-space-1);
  text-decoration: underline;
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
