<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import * as echarts from 'echarts/core'
import { BarChart, LineChart, PieChart } from 'echarts/charts'
import {
  DatasetComponent,
  GridComponent,
  LegendComponent,
  TitleComponent,
  TooltipComponent,
} from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import type { EChartsOption } from 'echarts'

/**
 * 图表容器（tasks 1.5.7，依据 plan 6.3 第 4 条与 AC-17）。
 *
 * <p><b>按需引入。</b>只注册本组件用到的三种图与必要组件，不用 `import * as echarts from 'echarts'`：
 * 全量包进产物约 1 MB，校内单机部署带宽有限，且首屏等待会直接落在看板上。
 *
 * <p><b>不可计算 ≠ 0。</b>{@code value} 为 {@code null} 时必须显示 {@code reason} 文案。
 * 这是本项目最容易出错的一处语义：分母为 0 时算出的「紧缺度为 0」与
 * 「根本没有数据可算」在界面上长得一模一样，而前者会让专业负责人得出
 * 「这门课不缺人」的相反结论（AC-17）。
 *
 * <p><b>口径版本角标</b>用插槽给出：指标口径会随参数调整而变化（plan 11.4），
 * 图上不带版本号，几个月后没人说得清这张图是按哪套口径画的。
 */
echarts.use([
  BarChart,
  LineChart,
  PieChart,
  DatasetComponent,
  GridComponent,
  LegendComponent,
  TitleComponent,
  TooltipComponent,
  CanvasRenderer,
])

const props = withDefaults(
  defineProps<{
    /** ECharts 配置；为空且无 reason 时显示空态 */
    option?: EChartsOption | null
    /** 单值指标；`null` 表示不可计算，此时必须给 reason */
    value?: number | null
    /** 不可计算的原因文案 */
    reason?: string | null
    /** 空态文案 */
    emptyText?: string
    height?: number
  }>(),
  {
    option: null,
    value: undefined,
    reason: null,
    emptyText: '无符合条件的数据',
    height: 320,
  },
)

const el = ref<HTMLDivElement | null>(null)
const chart = shallowRef<echarts.ECharts | null>(null)

/** 不可计算：value 明确为 null（而不是 undefined，后者表示「没传」） */
const notComputable = computed(() => props.value === null)

const hasChart = computed(() => !notComputable.value && props.option !== null)

const showEmpty = computed(() => !notComputable.value && props.option === null)

let observer: ResizeObserver | null = null

function render(): void {
  if (!el.value || !hasChart.value) {
    return
  }
  if (!chart.value) {
    chart.value = echarts.init(el.value)
  }
  chart.value.setOption(props.option ?? {}, true)
}

onMounted(() => {
  render()
  if (el.value) {
    // 用 ResizeObserver 而不是 window.onresize：侧栏折叠、Tab 切换都不触发 window 事件，
    // 只监听 window 会让图表在容器变化后保持旧尺寸、被裁掉一部分。
    observer = new ResizeObserver(() => chart.value?.resize())
    observer.observe(el.value)
  }
})

watch(() => props.option, render, { deep: true })

onBeforeUnmount(() => {
  observer?.disconnect()
  observer = null
  chart.value?.dispose()
  chart.value = null
})
</script>

<template>
  <div class="chart-card">
    <header class="chart-head">
      <h3 v-if="$slots.title" class="chart-title"><slot name="title" /></h3>
      <!-- 口径版本角标：不显示就没有人知道这张图按哪套口径画的 -->
      <span v-if="$slots.caliber" class="caliber"><slot name="caliber" /></span>
    </header>

    <div v-if="notComputable" class="chart-state chart-state--muted" :style="{ height: `${height}px` }">
      <p class="state-title">当前口径下不可计算</p>
      <p class="state-detail">{{ reason || '缺少必要数据，无法得出结论' }}</p>
    </div>

    <div v-else-if="showEmpty" class="chart-state chart-state--muted" :style="{ height: `${height}px` }">
      <p class="state-title">{{ emptyText }}</p>
      <p class="state-detail">可以调整时间范围或区域后再看</p>
    </div>

    <div v-else ref="el" class="chart-body" :style="{ height: `${height}px` }" />
  </div>
</template>

<style scoped>
.chart-card {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-sm);
  padding: var(--ti-space-4);
}

.chart-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
  margin-bottom: var(--ti-space-3);
}

.chart-title {
  font-size: var(--ti-font-md);
  font-weight: 600;
  color: var(--ti-color-text);
}

.caliber {
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-disabled);
}

.chart-body {
  width: 100%;
}

.chart-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: var(--ti-space-1);
  border: 1px dashed var(--ti-color-border);
  border-radius: var(--ti-radius-sm);
  text-align: center;
  padding: var(--ti-space-4);
}

.state-title {
  margin: 0;
  font-size: var(--ti-font-md);
  color: var(--ti-color-text-secondary);
  font-weight: 600;
}

.state-detail {
  margin: 0;
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-disabled);
  max-width: 42ch;
}
</style>
