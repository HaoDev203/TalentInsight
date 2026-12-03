<script setup lang="ts">
import { computed } from 'vue'
import type { MetricVO } from '@/types/api.generated'
import UncomputableHint from './UncomputableHint.vue'

/**
 * 指标卡（tasks 6.2.2，REQ-37~46 / AC-45 / AC-47 / BI-12）。
 *
 * <p><b>不可计算绝不显示 0。</b>生成的 `MetricVO.value` 声明为 `number`，但后端在
 * 分母为 0、样本不足时会下发 `value=null` + `reason`（`MetricControllerTest` 断言过）。
 * 这处类型与运行时不一致属于「登记偏差」：本轮不改 `types/api.generated.ts`，
 * 组件按运行时事实判定，先赋给 `unknown` 再比较，避免用 0 冒充算不出来的指标。
 *
 * <p><b>PP 不是百分比增长率。</b>`deltaType` 是后端中文码「同比 / 环比 / PP」；
 * PP 是「两个占比直接相减」的百分点差值（34.7 − 28.5 = 6.2 PP），
 * 只带 `PP` 后缀，不写「增长 6.2%」。同比/环比的 `delta` 量纲随指标变
 * （MET-01 是百分比，MET-04 季度新增是绝对家数），组件不臆造百分号。
 */
const props = withDefaults(
  defineProps<{
    title: string
    metric: MetricVO
    unit?: string
    precision?: number
    progress?: boolean
  }>(),
  {
    unit: '',
    precision: 2,
    progress: false,
  },
)

/** 先取成 unknown：generated 类型写的是 number，运行时却可能是 null。 */
const rawValue = computed<unknown>(() => props.metric?.value)
const uncomputable = computed(
  () =>
    rawValue.value === null ||
    rawValue.value === undefined ||
    typeof rawValue.value !== 'number' ||
    Number.isNaN(rawValue.value),
)
const valueNumber = computed<number | null>(() =>
  uncomputable.value ? null : (rawValue.value as number),
)

const valueText = computed(() =>
  valueNumber.value === null ? '' : `${valueNumber.value.toFixed(props.precision)}${props.unit}`,
)

const deltaType = computed(() => (props.metric?.deltaType ?? '').trim())
const hasDelta = computed(
  () =>
    !uncomputable.value &&
    deltaType.value !== '' &&
    typeof props.metric?.delta === 'number' &&
    Number.isFinite(props.metric.delta),
)

/**
 * delta 舍入到 precision 位，再去掉无意义的尾随零：
 * PP 的 6.2 要显示成「+6.2 PP」（tasks 6.3.6 的原文），而不是「+6.20 PP」或浮点的
 * 6.199999999999996。主数值仍固定两位小数。
 */
function deltaNumberText(delta: number): string {
  const rounded = Number(delta.toFixed(props.precision))
  return `${rounded > 0 ? '+' : ''}${rounded}`
}

const deltaText = computed(() => {
  if (!hasDelta.value) {
    return ''
  }
  const num = deltaNumberText(props.metric.delta)
  // 同比/环比保留中文码作为前缀但不加单位；PP 只给「数值 + PP」，不写「增长 %」
  return deltaType.value === 'PP' ? `${num} PP` : `${deltaType.value} ${num}`
})

const showProgress = computed(
  () =>
    props.progress &&
    valueNumber.value !== null &&
    valueNumber.value >= 0 &&
    valueNumber.value <= 100,
)
</script>

<template>
  <section class="metric-card">
    <header class="head">
      <h3 class="title">{{ title }}</h3>
      <el-tooltip
        v-if="metric.calculatorVersion"
        :content="`指标口径版本：${metric.calculatorVersion}`"
        placement="top"
      >
        <span class="version" tabindex="0">口径 {{ metric.calculatorVersion }}</span>
      </el-tooltip>
    </header>

    <!-- null 只走这一条路径：不渲染数值、delta 或进度条，更不回落成 0 -->
    <UncomputableHint v-if="uncomputable" :reason="metric.reason" />

    <template v-else>
      <p class="value">{{ valueText }}</p>
      <p v-if="deltaText" class="delta">{{ deltaText }}</p>
      <div
        v-if="showProgress"
        class="progress"
        role="progressbar"
        :aria-valuenow="valueNumber ?? 0"
        aria-valuemin="0"
        aria-valuemax="100"
      >
        <div class="progress-fill" :style="{ width: `${valueNumber ?? 0}%` }" />
      </div>
    </template>
  </section>
</template>

<style scoped>
/* 指标卡是首屏唯一的「真数值」容器：给一层描边 + 极浅投影，与图表卡同一档层次 */
.metric-card {
  height: 100%;
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-sm);
  padding: var(--ti-space-4) var(--ti-space-4) 18px;
  transition: border-color var(--ti-motion-fast) ease;
}

.metric-card:hover {
  border-color: var(--ti-color-border-strong);
}

.head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-2);
  margin-bottom: var(--ti-space-2);
}

/* 标题压到 13px 灰字：一张卡只该有一个主角，就是下面那个数 */
.title {
  font-size: var(--ti-font-sm);
  font-weight: 600;
  letter-spacing: 0.2px;
  color: var(--ti-color-text-secondary);
}

/*
 * 口径版本是辅助信息，不是状态：只留一行灰字，不加浅底标签。
 * 9 张卡各挂一个彩色角标会把「口径 v1」变成第二显眼的元素，抢主数值的注意力；
 * 版本号仍需可见（AC 要求随卡片展示），只是降到「需要时才看」的层级。
 */
.version {
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-disabled);
  white-space: nowrap;
  cursor: help;
}

.version:hover,
.version:focus-visible {
  color: var(--ti-color-text-secondary);
}

.value {
  margin: 0;
  font-size: var(--ti-font-3xl);
  font-weight: 600;
  line-height: 1.2;
  letter-spacing: -0.6px;
  color: var(--ti-color-text);
  font-variant-numeric: tabular-nums;
}

/* 状态按重要性金字塔：delta 是次级信息，用浅底深字，不抢主数值 */
.delta {
  display: inline-block;
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-info-text);
  background: var(--ti-color-info-bg);
  border-radius: var(--ti-radius-sm);
  padding: 2px var(--ti-space-2);
}

.progress {
  margin-top: var(--ti-space-3);
  height: 6px;
  border-radius: 999px;
  background: var(--ti-color-bg-hover);
  overflow: hidden;
}

.progress-fill {
  height: 100%;
  border-radius: inherit;
  background: var(--ti-gradient-brand);
  transition: width var(--ti-motion-fast) ease-out;
}
</style>
