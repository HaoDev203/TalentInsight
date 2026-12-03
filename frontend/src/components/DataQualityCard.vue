<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import DataTable from '@/components/DataTable.vue'
import UncomputableHint from '@/components/UncomputableHint.vue'
import { useAsync } from '@/composables/useAsync'
import {
  getQualityScore,
  type DqIssueQueryParams,
  SCORE_UNAVAILABLE,
  listDqIssues,
} from '@/api/governance'
import type { MetricVO } from '@/types/api.generated'

/**
 * MET-10 数据质量卡（tasks 6.3.10 / AC-53）。
 *
 * <p><b>P-27 显式登记。</b>`getQualityScore()` 会直接抛出「后端未提供质量评分端点（P-27）」；
 * 这里调用并捕获，把原因原样显示，**不显示评分、不用 0 冒充算过了**。
 * 后端根本没有 `/governance/score`，伪造一个 0 分或空对象都会被读成「质量已评估」。
 *
 * <p>三要素（完整性 / 规范性 / 一致性）各自下钻到真实存在的
 * `/governance/dq-issues` 台账；只在用户点击时取数，首屏不额外发请求。
 */
const props = withDefaults(
  defineProps<{
    metric?: MetricVO | null
    loading?: boolean
    error?: string | null
  }>(),
  { metric: null, loading: false, error: null },
)

type IssuesPage = Awaited<ReturnType<typeof listDqIssues>>

/** 显式取一次缺失能力，拿到的是原因而不是评分。 */
const scoreReason = (() => {
  try {
    getQualityScore()
    return SCORE_UNAVAILABLE
  } catch (err) {
    return err instanceof Error ? err.message : SCORE_UNAVAILABLE
  }
})()

const ELEMENTS = ['完整性', '规范性', '一致性'] as const
const active = ref<string | null>(null)
const issues = useAsync<IssuesPage, DqIssueQueryParams>((signal, params) =>
  listDqIssues(params ?? {}, signal),
)

const columns = [
  { key: 'issueType', label: '问题类型' },
  { key: 'fieldName', label: '字段' },
  { key: 'status', label: '状态' },
  { key: 'foundAt', label: '发现时间' },
]

const rows = computed<Record<string, unknown>[]>(() =>
  (issues.state.value.data?.list ?? []).map((item) => ({
    issueType: item.issueType,
    fieldName: item.fieldName,
    status: item.status,
    foundAt: item.foundAt,
  })),
)

const uncomputable = computed(() => {
  if (!props.metric) return false
  const value: unknown = props.metric.value
  return value === null || value === undefined || typeof value !== 'number' || Number.isNaN(value)
})

function drill(key: string): void {
  active.value = key
  // 登记偏差：DqIssueVO.issueType 的取值未在前端登记，三要素中文名直接作为过滤条件回传
  void issues.run({ issueType: key, page: 1, size: 20 })
}

onBeforeUnmount(() => issues.cancel())
</script>

<template>
  <section class="quality">
    <header class="head">
      <h3 class="title">数据质量（MET-10）</h3>
      <span class="caliber">口径版本：{{ metric?.calculatorVersion || '未提供' }}</span>
    </header>

    <!-- 缺失端点：只有原因，没有评分、没有 0 -->
    <div class="unavailable" role="status">
      <p class="unavailable-title">{{ scoreReason }}</p>
      <p class="unavailable-detail">
        plan 6.2 未提供 /governance/score；本卡片不显示质量评分，也不以零分或空对象冒充评估结果。
      </p>
    </div>

    <UncomputableHint v-if="uncomputable" :reason="metric?.reason" />

    <div v-if="loading" class="state">正在加载…</div>
    <div v-else-if="error || issues.state.value.error" class="state state--error">
      加载失败：{{ error || issues.state.value.error }}
    </div>
    <template v-else>
      <div class="elements" role="group" aria-label="质量三要素下钻">
        <button
          v-for="key in ELEMENTS"
          :key="key"
          type="button"
          :class="{ active: active === key }"
          @click="drill(key)"
        >
          {{ key }}
        </button>
      </div>

      <p v-if="active" class="note">下钻：{{ active }} 的台账记录（过滤条件随请求回传）。</p>
      <p v-else class="note">点击三要素之一下钻到质量台账；分母为零时显示原因而非零值。</p>

      <DataTable
        :columns="columns"
        :rows="rows"
        :loading="issues.state.value.loading"
        empty-text="无符合条件数据"
      />
    </template>
  </section>
</template>

<style scoped>
.quality {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  box-shadow: var(--ti-shadow-sm);
  padding: var(--ti-space-4);
}

.head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
  margin-bottom: var(--ti-space-3);
}

.title {
  margin: 0;
  font-size: var(--ti-font-md);
  font-weight: 600;
  color: var(--ti-color-text);
}

.caliber {
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-disabled);
}

.unavailable {
  padding: var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-warning-bg);
  color: var(--ti-color-warning-text);
  margin-bottom: var(--ti-space-3);
}

.unavailable-title {
  margin: 0;
  font-size: var(--ti-font-md);
  font-weight: 600;
}

.unavailable-detail {
  margin: var(--ti-space-1) 0 0;
  font-size: var(--ti-font-sm);
}

.elements {
  display: flex;
  gap: var(--ti-space-2);
  margin-bottom: var(--ti-space-3);
}

.elements button {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-1) var(--ti-space-3);
  cursor: pointer;
}

.elements button.active {
  color: var(--ti-color-text-inverse);
  background: var(--ti-color-primary);
  border-color: var(--ti-color-primary);
}

.state {
  padding: var(--ti-space-6) var(--ti-space-3);
  text-align: center;
  color: var(--ti-color-text-disabled);
  font-size: var(--ti-font-sm);
}

.state--error {
  color: var(--ti-color-danger-text);
  background: var(--ti-color-danger-bg);
  border-radius: var(--ti-radius-sm);
}

.note {
  margin: 0 0 var(--ti-space-3);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}
</style>
