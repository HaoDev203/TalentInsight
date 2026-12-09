<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { getCooccurrence, getShortageTags } from '@/api/skills'
import type { EChartsOption } from 'echarts'
import BaseChart from '@/components/BaseChart.vue'
import type { PageParams, PageResult } from '@/api/request'
import { useAsync } from '@/composables/useAsync'
import { useFilterStore } from '@/stores/filter'
import { useUserStore } from '@/stores/user'
import type { CooccurrenceVO, UnmappedTagVO } from '@/types/api.generated'

/**
 * 紧缺分析（tasks 6.8.5 / SCN-03、SCN-04 / REQ-38 / AC-46 / D-32）。
 *
 * <p><b>紧缺 = 课程覆盖缺口，不是「招聘人数多」</b>（D-32）：入口数据复用治理域的
 * 未映射外部标签分页（`api/skills.ts` 不另发一次 axios，也不拼不存在的
 * `/analysis/tags/unmapped`）。页面不显示紧缺指数、不设状态分级（D-23）。
 *
 * <p><b>下钻到的是「该标签的同现技能」，不是「原文」</b>（v0.43 订正）：`UnmappedTagVO`
 * 里没有 `originUrl` / `postId`，也没有逐帖下钻端点，原任务书写的「可追到原文链接」
 * 从未成立——本页显式说明不出处，不拼接伪造的直链。
 *
 * <p><b>时间窗必填（AC-13）</b>：`from`/`to` 取顶栏全局筛选，下钻时一并传给共现接口。
 * 曾经此处只传 `topN`，服务端按 AC-13 抛 40001，下钻必然报错。
 *
 * <p><b>教师隐藏可唯一定位校外企业的字段（spec 4.3 / BI-08、Phase 6 检查点）。</b>
 * 企业名称、企业标识、原文链接 / 帖子链接都属于「校外明细」，教师只见聚合。
 * `visibleDetail()` 在下钻明细里按角色过滤这些键；同时后端
 * `UnmappedTagVO` 结构上就没有下发这类字段，本页也不拼接任何原文直链。
 * <b>这段判断只是界面可见性，不是安全边界</b>：真正的裁决在网关鉴权与服务端
 * 数据范围校验（plan 7.1），把前端隐藏当边界会漏掉改一行 JS 就能看到的请求。
 *
 * <p><b>教师打开本页会拿到 403</b>（`unmapped` 白名单只有数据分析员与专业负责人；
 * spec 4.4「紧缺结果查看」对教师是 △，OI-18 待裁定，实现默认拒绝）。这是权限设计，
 * 不是故障——所以页面显示「按 OI-18 待裁定」的原因说明，而不是一行 403 红字。
 *
 * <p><b>数据未维护不等于不缺课</b>：空列表给出原因文案，不输出「空清单」冒充结论。
 */
const user = useUserStore()
const filter = useFilterStore()
const isTeacher = computed(() => user.hasRole('TEACHER'))

/** 顶栏区间 → 后端口径 `yyyy-MM`；任一端为空即视为未选窗口（不是「全部时间」）。 */
const from = computed(() => (filter.state.startDate ?? '').slice(0, 7))
const to = computed(() => (filter.state.endDate ?? '').slice(0, 7))
const hasWindow = computed(() => Boolean(from.value && to.value))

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
  getCooccurrence(activeTagId.value, { topN: 10, from: from.value, to: to.value }, signal),
)
// 顶层 ref 才能在模板里自动解包；直接写 tagsAsync.state.loading 取到的是 ref 对象
const tagState = tagsAsync.state
const coState = co.state

/**
 * 教师看到的是「待裁定」，不是「加载失败」：403 是 spec 4.4 的 △ + OI-18 默认拒绝，
 * 把权限设计渲染成红色报错，会让人去查一个并不存在的故障。
 */
const tagErrorText = computed(() => {
  const raw = tagState.value.error
  if (!raw) return null
  return isTeacher.value
    ? `按 OI-18「教师能否查看紧缺结果」待裁定，当前默认不允许（${raw}）`
    : raw
})

const sortedTags = computed<UnmappedTagVO[]>(() =>
  [...(tagState.value.data?.list ?? [])].sort(
    (a, b) => b.postCount - a.postCount || a.id.localeCompare(b.id, 'zh-CN'),
  ),
)

/**
 * 分页只切分**已按引用频次全局降序**的清单，不改成逐页请求后端：
 * ① 接口契约不变（`getShortageTags` 仍一次取 size:100，AC-13 的时间窗只作用于下钻）；
 * ② 若按后端分页，每页各自排序会破坏「全局降序」这一口径。
 * 序号用全局位置 `pageStart + index + 1`，翻页后不会从 1 重新数。
 */
const PAGE_SIZE = 10
const currentPage = ref(1)
const totalPages = computed(() => Math.max(1, Math.ceil(sortedTags.value.length / PAGE_SIZE)))
const pageStart = computed(() => (currentPage.value - 1) * PAGE_SIZE)
const pagedTags = computed<UnmappedTagVO[]>(() =>
  sortedTags.value.slice(pageStart.value, pageStart.value + PAGE_SIZE),
)

const activeTag = computed<UnmappedTagVO | null>(
  () => sortedTags.value.find((tag) => tag.id === activeTagId.value) ?? null,
)
const coItems = computed(() => coState.value.data?.items ?? [])

/**
 * 清单右侧的相对频次条只是把 `postCount` 映射到长度（最大值 = 100%），
 * 不产生任何新指标、也不推断缺口程度——纯展示用，避免改动 D-32 的口径。
 */
const maxPostCount = computed(() =>
  sortedTags.value.reduce((max, tag) => Math.max(max, tag.postCount), 1),
)

/* ---- 图表（2026-12-09 用户裁决：紧缺分析也要有图）----
 * 全部从本页已加载的数据派生：清单图与分类饼图读 sortedTags（接口一次取全、全局降序，
 * 不是「只画当前页」），同现条形图读 coItems（与下方表格同一次请求）。
 * 不新增接口调用，也不引入清单里没有的维度（无紧缺档位、无状态分级，D-23 / D-32 口径不动）。
 */
function chartPalette(): string[] {
  if (typeof document === 'undefined') return []
  const root = document.documentElement
  const read = (name: string) => getComputedStyle(root).getPropertyValue(name).trim()
  return [
    read('--ti-color-primary'),
    read('--ti-color-success'),
    read('--ti-color-warning'),
    read('--ti-color-danger'),
    read('--ti-color-info'),
  ]
}

const showTagCharts = computed(
  () => !tagState.value.loading && !tagErrorText.value && sortedTags.value.length > 0,
)

/** 紧缺标签引用频次 Top 15：横条，最高在最上（category 轴自下而上渲染，故反序）。 */
const tagBarOption = computed<EChartsOption | null>(() => {
  if (!showTagCharts.value) return null
  const top = sortedTags.value.slice(0, 15).map((tag) => ({ name: tag.name, count: tag.postCount }))
  return {
    color: chartPalette()[0],
    tooltip: { trigger: 'axis' },
    grid: { left: 104, right: 28, top: 12, bottom: 24 },
    xAxis: { type: 'value', minInterval: 1 },
    yAxis: {
      type: 'category',
      data: top.map((t) => t.name).reverse(),
      axisLabel: { width: 92, overflow: 'truncate' },
    },
    series: [
      { name: '引用频次', type: 'bar', data: top.map((t) => t.count).reverse(), barMaxWidth: 14 },
    ],
  }
})

/** 标签分类构成：按清单内标签个数计（不是按引用频次），口径写在角标上。 */
const categoryOption = computed<EChartsOption | null>(() => {
  if (!showTagCharts.value) return null
  const counter = new Map<string, number>()
  for (const tag of sortedTags.value) {
    const key = tag.category || '未分类'
    counter.set(key, (counter.get(key) ?? 0) + 1)
  }
  if (counter.size === 0) return null
  return {
    color: chartPalette(),
    tooltip: { trigger: 'item', formatter: '{b}：{c} 个（{d}%）' },
    legend: { bottom: 0, type: 'scroll' },
    series: [
      {
        name: '标签分类',
        type: 'pie',
        radius: ['42%', '68%'],
        center: ['50%', '44%'],
        itemStyle: { borderRadius: 3, borderWidth: 1, borderColor: 'transparent' },
        label: { formatter: '{d}%' },
        data: [...counter.entries()].map(([name, value]) => ({ name, value })),
      },
    ],
  }
})

/** 同现技能共现占比：环形饼图。与下钻表格同一份数据，扇区角读占比、精确值看悬浮与表格。 */
const coPieOption = computed<EChartsOption | null>(() => {
  if (coItems.value.length === 0) return null
  return {
    color: chartPalette(),
    tooltip: { trigger: 'item', formatter: '{b}：{c} 次（{d}%）' },
    legend: { bottom: 0, type: 'scroll' },
    series: [
      {
        name: '同现技能共现占比',
        type: 'pie',
        radius: ['40%', '66%'],
        center: ['50%', '42%'],
        avoidLabelOverlap: true,
        itemStyle: { borderRadius: 3, borderWidth: 1, borderColor: 'transparent' },
        label: { formatter: '{b} {d}%' },
        data: coItems.value.map((item) => ({ name: item.name, value: item.count })),
      },
    ],
  }
})

function barWidth(count: number): string {
  // 最低 6%：引用 1 次的标签也要看得见条，否则视觉上像「没有数据」
  return `${Math.max(6, Math.round((count / maxPostCount.value) * 100))}%`
}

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
  // 刷新 / 重新取数后回到第一页，避免数据变少时停在越界页码
  currentPage.value = 1
  await tagsAsync.run({ page: 1, size: 100 })
}

function goPage(page: number): void {
  if (page < 1 || page > totalPages.value) return
  currentPage.value = page
}

async function drill(tag: UnmappedTagVO): Promise<void> {
  activeTagId.value = tag.id
  if (!hasWindow.value) return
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

    <!--
      两栏工作台：左侧清单、右侧下钻常驻。原来把 20+ 个标签排成单列下划线链接、
      右侧整片留白；下钻区又只在选中后才出现在页面最下方，用户点一下要滚很久。
      这里只重排 DOM 与样式：所有状态分支、文案、取数与权限判断保持原样。
    -->
    <div class="workspace">
      <section class="panel list-panel">
        <header class="panel-head">
          <div class="panel-head-text">
            <h3 class="card-title">紧缺标签（按引用频次降序）</h3>
            <p class="panel-note">点击标签查看同现技能与聚合依据</p>
          </div>
          <button type="button" class="btn-outline" @click="load()">刷新列表</button>
        </header>

        <p v-if="tagState.error" class="error-note">
          {{ isTeacher ? '紧缺标签不可见' : '紧缺标签加载失败' }}：{{ tagErrorText }}
          <button v-if="!isTeacher" type="button" class="btn-link" @click="load()">重试</button>
        </p>
        <p v-else-if="tagState.loading" class="state-note">正在加载…</p>
        <!-- 空列表是「依据不足」，不能画成一张空表读成「不缺课」 -->
        <p v-else-if="sortedTags.length === 0" class="insufficient" role="status">
          课程技能标签基线未维护（OI-13），或筛选范围内没有可归纳的紧缺标签输入。
          本次没有产出紧缺清单，不能据此得出本校不缺课的结论。
        </p>
        <template v-else>
          <!-- 列头与数据行共用同一套网格：清单按台账表格读，而不是一列无列名的链接 -->
          <div class="tag-head" aria-hidden="true">
            <span>#</span>
            <span>紧缺标签</span>
            <span>引用频次</span>
          </div>
          <ol class="tag-list">
            <li
              v-for="(tag, index) in pagedTags"
              :key="tag.id"
              class="tag-row"
              :class="{ 'is-active': activeTagId === tag.id }"
              @click="drill(tag)"
            >
              <span class="tag-rank" aria-hidden="true">{{ pageStart + index + 1 }}</span>
              <span class="tag-name">
                <button
                  type="button"
                  class="btn-drill"
                  :aria-pressed="activeTagId === tag.id"
                  :title="tag.name"
                  @click.stop="drill(tag)"
                >
                  {{ tag.name }}
                </button>
                <span class="tag-category">{{ tag.category || '未分类' }}</span>
              </span>
              <span class="tag-meter">
                <span class="tag-bar" aria-hidden="true">
                  <i :style="{ width: barWidth(tag.postCount) }"></i>
                </span>
                <span class="tag-count"><strong>{{ tag.postCount }}</strong> 次引用</span>
              </span>
            </li>
          </ol>
        </template>
        <!-- 分页控件：只在多页时出现；信息只读 sortedTags 长度与页码，不产生任何新指标 -->
        <div v-if="totalPages > 1" class="pager">
          <span class="pager-info">共 {{ sortedTags.length }} 条 · 第 {{ currentPage }}/{{ totalPages }} 页</span>
          <div class="pager-actions">
            <button
              type="button"
              class="pager-btn"
              :disabled="currentPage === 1"
              @click="goPage(currentPage - 1)"
            >上一页</button>
            <button
              type="button"
              class="pager-btn"
              :disabled="currentPage === totalPages"
              @click="goPage(currentPage + 1)"
            >下一页</button>
          </div>
        </div>
        <p v-if="!hasWindow" class="insufficient" role="status">
          请先在顶栏选择起止月份：时间窗必填（AC-13），下钻的同现查询不带区间会被后端拒绝。
        </p>
      </section>

      <aside class="panel detail-panel" aria-label="技能下钻明细">
        <template v-if="activeTag">
          <div class="detail-head">
            <h3 class="card-title">下钻：{{ activeTag.name }}</h3>
            <p class="hint">下钻只展示可回溯的聚合依据，以及单技能 Top N 同现（D-31）。</p>
          </div>

          <ul class="detail">
            <li v-for="[key, value] in visibleDetail(detailEntries)" :key="key">
              <span class="detail-key">{{ detailLabel(key) }}</span>
              <span class="detail-value">{{ value }}</span>
            </li>
          </ul>

          <!-- 原文线索说明区已按 2026-12-09 用户裁决移除：开发向口径文案不进正式界面；
               「不伪造出处」的约束仍在——面板里没有任何原文链接元素。 -->

          <p v-if="!hasWindow" class="insufficient" role="status">
            已选标签，但还没有时间窗：请先在顶栏选择起止月份（AC-13），再点一次标签加载同现。
          </p>
          <p v-else-if="coState.error" class="error-note">同现加载失败：{{ coState.error }}</p>
          <p v-else-if="coState.loading" class="state-note">正在加载同现技能…</p>
          <p v-else-if="coItems.length === 0" class="hint">
            该标签在所选区间内没有可计算的支持度样本（分母为零），不输出 0% 冒充结论。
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
          <!-- 同现占比图：直接放在同现技能表下面，与表格同一份请求；扇区读占比、精确值看表格 -->
          <BaseChart
            v-if="coItems.length > 0"
            class="co-chart"
            :option="coPieOption"
            :height="240"
            empty-text="暂无同现技能数据"
          >
            <template #title>同现技能共现占比</template>
            <template #caliber>支持度见上表</template>
          </BaseChart>
        </template>

        <!-- 未选标签时右侧不是空白：把页面已有的口径文案结构化，不画假数据、不新增指标 -->
        <div v-else class="detail-empty">
          <h3 class="card-title">下钻明细</h3>
          <p class="detail-empty-lead">
            从左侧清单选择一个紧缺标签，这里会展示该标签的聚合依据、同现技能 Top N 与出处说明。
          </p>
          <ul class="detail-facts">
            <li>
              <span class="fact-label">清单口径</span>
              <span class="fact-value">课程覆盖缺口（D-32），非招聘人数</span>
            </li>
            <li>
              <span class="fact-label">排序方式</span>
              <span class="fact-value">按引用频次降序</span>
            </li>
            <li>
              <span class="fact-label">下钻范围</span>
              <span class="fact-value">单技能 Top N 同现（D-31）</span>
            </li>
            <li>
              <span class="fact-label">查询条件</span>
              <span class="fact-value">起止月份必填（AC-13）</span>
            </li>
          </ul>
        </div>
      </aside>
    </div>

    <!--
      紧缺分布图带：放在两栏工作区之后，两张清单总览图（与清单同一次请求）并排铺开；
      同现占比图已移入下钻面板、紧贴同现技能表。窄屏折单列。
    -->
    <section v-if="showTagCharts" class="charts-band" aria-label="紧缺标签分布图表">
      <BaseChart :option="tagBarOption" :height="320" empty-text="暂无紧缺标签数据">
        <template #title>紧缺标签引用频次（Top 15）</template>
        <template #caliber>全量清单 {{ sortedTags.length }} 条，按引用频次降序</template>
      </BaseChart>
      <BaseChart :option="categoryOption" :height="320" empty-text="暂无分类数据">
        <template #title>标签分类构成</template>
        <template #caliber>按清单内标签个数</template>
      </BaseChart>
    </section>
  </section>
</template>

<style scoped>
/*
 * 版式：左「清单」右「下钻」两栏，替代原来单列 20+ 行下划线链接 + 右侧整片留白。
 * 通用层级（页头短竖条、标题/副标题字号、card-title 锚点、面板投影、说明文字 13px）
 * 由 styles/content-pages.css 统一提供，这里只写本页特有的结构与密度。
 */
.page {
  max-width: var(--ti-content-max-width);
}

.head {
  margin-bottom: var(--ti-space-4);
}

.subtitle,
.hint,
.state-note,
.panel-note {
  color: var(--ti-color-text-secondary);
}

.subtitle,
.hint,
.state-note {
  margin: var(--ti-space-2) 0 0;
  line-height: var(--ti-line-normal);
}

.workspace {
  display: grid;  grid-template-columns: minmax(0, 1.1fr) minmax(340px, 0.9fr);
  /* 两栏等高：右栏不再是一块只到一半高的「半截面板」，底部露出一截页面底色 */
  align-items: stretch;
  gap: var(--ti-space-4);
}

.panel {
  min-width: 0;
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
}

/* 右栏常驻并吸附：清单滚动时下钻依据一直在视野里，不用回到页底找。
   flex 列让空态能把「引导语」垂直居中、把口径块压到底边，留白变成构图而不是空缺。
   分页后不设固定最小高度：两栏完全由内容等高，翻到最后一页也不会出现一截空底板。 */
.detail-panel {
  position: sticky;
  top: var(--ti-space-4);
  display: flex;
  flex-direction: column;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ti-space-3);
}

.panel-head-text {
  min-width: 0;
}

.panel-note {
  margin: 4px 0 0;
  font-size: var(--ti-font-xs);
  letter-spacing: 0.2px;
}

/* ---- 左栏：台账式清单（列头 + 名称组 + 标尺组） ---- */
/*
 * 原来「序号 / 名称 1fr / 分类 auto / 条 92px / 次数 auto」五列，名称列吃掉
 * 剩余空间：BIM 到「工具」之间被拉出约 60% 行宽的空白，条却只有 92px，
 * 一行读起来像左右两坨互不相关的内容。改成三列：分类紧跟名称成「文本组」，
 * 频次条弹性铺开成「标尺组」，被释放的宽度变成可读的长度轴而不是空白。
 */
.tag-head,
.tag-row {
  display: grid;
  grid-template-columns: 30px minmax(0, 1fr) minmax(190px, 240px);
  align-items: center;
  gap: var(--ti-space-3);
  padding-left: var(--ti-space-3);
  padding-right: var(--ti-space-3);
}

.tag-head {
  margin-top: var(--ti-space-3);
  padding-top: var(--ti-space-2);
  padding-bottom: var(--ti-space-2);
  border-top: 1px solid var(--ti-color-border-strong);
  border-bottom: 1px solid var(--ti-color-border);
  background: var(--ti-color-bg-subtle);
  color: var(--ti-color-text-secondary);
  font-size: var(--ti-font-xs);
  font-weight: 600;
  letter-spacing: 0.3px;
}

.tag-head span:last-child {
  text-align: right;
}

.tag-list {
  list-style: none;
  margin: 0;
  padding: 0;
}

.tag-row {
  /* 整行都是下钻热区，不再只有标签名那一小块能点 */
  cursor: pointer;
  /* 纵向节奏用长写：只写 padding 简写会覆盖共享基线里的横向内缩 */
  padding-top: var(--ti-space-2);
  padding-bottom: var(--ti-space-2);
  border-bottom: 1px solid var(--ti-color-border);
  border-radius: 0;
  transition:
    background var(--ti-motion-fast) ease,
    box-shadow var(--ti-motion-fast) ease;
}

.tag-row:last-child {
  border-bottom: 0;
}

.tag-row:hover {
  background: var(--ti-color-bg-subtle);
}

.tag-row.is-active {
  background: var(--ti-color-primary-bg);
  box-shadow: inset 3px 0 0 var(--ti-color-primary);
}

.tag-rank {
  font-size: var(--ti-font-xs);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  color: var(--ti-color-text-disabled);
}

.tag-row.is-active .tag-rank {
  color: var(--ti-color-primary);
}

/* 名称组：按钮与分类胶囊贴在一起，不再各自占一列把行拉散 */
.tag-name {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  min-width: 0;
}

.btn-drill {
  flex: 0 1 auto;
  min-width: 0;
  font: inherit;
  font-size: var(--ti-font-md);
  font-weight: 600;
  text-align: left;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  color: var(--ti-color-text);
  background: transparent;
  border: 0;
  padding: 0;
  cursor: pointer;
}

.btn-drill:hover {
  color: var(--ti-color-primary);
  text-decoration: underline;
}

.tag-row.is-active .btn-drill {
  color: var(--ti-color-primary);
}

.tag-category {
  flex: 0 0 auto;
  padding: 2px 7px;
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-hover);
  color: var(--ti-color-text-secondary);
  font-size: var(--ti-font-xs);
  font-weight: 600;
  white-space: nowrap;
}

.tag-row.is-active .tag-category {
  background: var(--ti-color-bg-elevated);
  color: var(--ti-color-primary);
}

/* 标尺组：条弹性填充，数值固定宽右对齐，21 行的数字落在同一条竖线上 */
.tag-meter {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  min-width: 0;
}

.tag-bar {
  flex: 1 1 auto;
  min-width: 36px;
  display: block;
  height: 6px;
  border-radius: 999px;
  background: var(--ti-color-bg-hover);
  overflow: hidden;
}

.tag-bar i {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: var(--ti-gradient-brand);
}

.tag-row.is-active .tag-bar {
  background: var(--ti-color-bg-elevated);
}

.tag-count {
  flex: 0 0 auto;
  width: 74px;
  text-align: right;
  white-space: nowrap;
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-secondary);
}

.tag-count strong {
  margin-right: 2px;
  font-size: var(--ti-font-lg);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  color: var(--ti-color-text);
}

.tag-row.is-active .tag-count strong {
  color: var(--ti-color-primary);
}

/* ---- 分页：只切分已排序清单，不新增请求、不改全局排序 ---- */
.pager {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-3);
  padding-top: var(--ti-space-3);
  border-top: 1px solid var(--ti-color-border-strong);
}

.pager-info {
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-secondary);
  font-variant-numeric: tabular-nums;
}

.pager-actions {
  display: flex;
  gap: var(--ti-space-2);
}

.pager-btn {
  font: inherit;
  font-size: var(--ti-font-md);
  font-weight: 600;
  min-height: var(--ti-control-height);
  padding: 0 var(--ti-space-4);
  color: var(--ti-color-text);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  cursor: pointer;
  transition:
    border-color var(--ti-motion-fast) ease,
    color var(--ti-motion-fast) ease,
    background var(--ti-motion-fast) ease;
}

.pager-btn:hover:not(:disabled) {
  border-color: var(--ti-color-primary);
  color: var(--ti-color-primary);
  background: var(--ti-color-primary-bg);
}

.pager-btn:disabled {
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-subtle);
  cursor: not-allowed;
}

/* ---- 右栏：下钻明细 ---- */
.detail-head {
  padding-bottom: var(--ti-space-3);
  border-bottom: 1px solid var(--ti-color-border);
}

.detail-head .hint {
  margin-top: var(--ti-space-1);
}

.detail {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: var(--ti-space-2) var(--ti-space-4);
  list-style: none;
  margin: var(--ti-space-3) 0 0;
  padding: 0;
}

.detail li {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-2);
  min-width: 0;
  padding: 5px 0;
  border-bottom: 1px dashed var(--ti-color-border);
}

.detail-key {
  flex: 0 0 auto;
  color: var(--ti-color-text-secondary);
}

.detail-value {
  min-width: 0;
  font-weight: 600;
  text-align: right;
  overflow-wrap: anywhere;
}

.sub-title {
  margin: 0 0 var(--ti-space-2);
  font-size: var(--ti-font-md);
  font-weight: 600;
}

.insufficient,
.error-note {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  line-height: var(--ti-line-normal);
}

.insufficient {
  background: var(--ti-color-warning-bg);
  color: var(--ti-color-warning-text);
}

.error-note {
  background: var(--ti-color-danger-bg);
  color: var(--ti-color-danger-text);
}

/* 未选标签时的占位：只讲「这里会出现什么」，不放任何示例数据。
   右栏与左栏等高后，把引导语放在垂直中心、口径块压到底边，
   原本一大片无组织的白底就变成「上标题 / 中引导 / 下口径」的构图。 */
.detail-empty {
  display: flex;
  flex-direction: column;
  flex: 1 1 auto;
  padding: 0;
}

.detail-empty-lead {
  /* auto 上下外边距把引导块推到剩余空间的正中：留白被分成对称的两段，
     而不是「顶部写完字、下面整片空」。淡底细框明确这是等待输入的区域。 */
  flex: 0 0 auto;
  margin: auto 0;
  padding: var(--ti-space-4) var(--ti-space-5);
  background: var(--ti-color-bg-subtle);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-sm);
  text-align: center;
  /* 中英混排时别把 "Top N" 拆成上行 Top、下行 N */
  text-wrap: balance;
  color: var(--ti-color-text-secondary);
  font-size: var(--ti-font-md);
  line-height: 1.8;
}

.detail-facts {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 var(--ti-space-4);
  list-style: none;
  margin: 0;
  padding-top: var(--ti-space-3);
  border-top: 1px solid var(--ti-color-border-strong);
}

.detail-facts li {
  display: block;
  padding: var(--ti-space-2) 0;
  border-bottom: 1px solid var(--ti-color-border);
  font-size: var(--ti-font-md);
}

.fact-label {
  display: block;
  margin-bottom: 3px;
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-secondary);
}

.fact-value {
  display: block;
  font-weight: 600;
  text-align: left;
  line-height: 1.45;
}

table {
  width: 100%;
  margin-top: var(--ti-space-3);
  border-collapse: collapse;
  font-size: var(--ti-font-md);
}

th {
  padding: var(--ti-space-2) var(--ti-space-2);
  text-align: left;
  font-weight: 600;
  font-size: var(--ti-font-xs);
  letter-spacing: 0.3px;
  color: var(--ti-color-text-secondary);
  background: var(--ti-color-bg-hover);
}

td {
  padding: var(--ti-space-2);
  border-bottom: 1px solid var(--ti-color-border);
  font-variant-numeric: tabular-nums;
}

tbody tr:hover td {
  background: var(--ti-color-bg-subtle);
}

.btn-outline,
.btn-link {
  flex: 0 0 auto;
  font: inherit;
  font-size: var(--ti-font-md);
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

code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--ti-font-xs);
  background: var(--ti-color-bg-hover);
  padding: 1px 4px;
  border-radius: var(--ti-radius-sm);
}

/* 图表带：工作区下方整幅铺开，两图并排；窄屏折单列 */
.charts-band {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--ti-space-4);
  margin-top: var(--ti-space-4);
}

/* 下钻面板内的同现占比图：紧贴同现技能表 */
.co-chart {
  margin-top: var(--ti-space-3);
}

@media (max-width: 1180px) {
  .workspace {
    grid-template-columns: minmax(0, 1fr);
  }

  .detail-panel {
    position: static;
  }

  /* 单栏后清单变宽：标尺列按比例分，避免名称列被拉到整屏宽 */
  .tag-head,
  .tag-row {
    grid-template-columns: 30px minmax(0, 1fr) minmax(190px, 0.8fr);
  }
}

@media (max-width: 720px) {
  .tag-head,
  .tag-row {
    grid-template-columns: 26px minmax(0, 1fr) 96px;
    gap: var(--ti-space-2);
  }

  .tag-bar {
    display: none;
  }

  .pager {
    flex-wrap: wrap;
  }
}
</style>
