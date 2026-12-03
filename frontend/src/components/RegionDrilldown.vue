<script setup lang="ts">
import { computed } from 'vue'
import type { RegionDrilldownVO } from '@/types/api.generated'

/**
 * 6.4.3 省→市两级下钻（REQ-11 / AC-14）。
 *
 * <p><b>合计不一致必须显式告警。</b>各市之和与 `provinceTotal` 不等时，界面同时给出
 * 两个原始数并说明「未做取整」，绝不静默取其一——静默取整会把数据质量问题伪装成
 * 一份看起来自洽的下钻结果。
 *
 * <p><b>下钻带筛选。</b>点「查看市级拆分」把当前 `filters` 整体随 `region` 回抛，
 * 页面据此发起带条件的 `getRegionDrilldown`；只传 region 会让市级结果退回全量时间 /
 * 全区域，与省级合计对不上。
 *
 * <p><b>warnings 原样可见</b>，`singleNode` 只作说明，不把告警吞成空态；
 * 无法解析的计数不折算成零值，也不参与合计核对。
 */
const props = withDefaults(
  defineProps<{
    drilldown?: RegionDrilldownVO | null
    filters?: Record<string, string | null>
    province?: string | null
    loading?: boolean
    error?: string | null
  }>(),
  { drilldown: null, filters: () => ({}), province: null, loading: false, error: null },
)

const emit = defineEmits<{
  (e: 'drilldown', value: { region: string; filters: Record<string, string | null> }): void
}>()

const warnings = computed(() => props.drilldown?.warnings ?? [])
const singleNode = computed(() => props.drilldown?.singleNode ?? false)

const cities = computed(() =>
  (props.drilldown?.cities ?? []).map((c) => {
    const value = Number(c.count)
    return {
      city: c.city,
      raw: c.count,
      value,
      valid: c.count != null && c.count !== '' && Number.isFinite(value),
    }
  }),
)
const invalidCount = computed(() => cities.value.filter((c) => !c.valid).length)
const citySum = computed(() =>
  cities.value.filter((c) => c.valid).reduce((sum, c) => sum + c.value, 0),
)
const provinceTotal = computed(() => {
  const raw = props.drilldown?.provinceTotal
  const value = Number(raw)
  return raw != null && raw !== '' && Number.isFinite(value) ? value : null
})

/** 只在全部市级计数都可解析时判定不等，否则先登记「无法解析」而不是报一个假的不一致。 */
const mismatch = computed(
  () =>
    provinceTotal.value !== null &&
    cities.value.length > 0 &&
    invalidCount.value === 0 &&
    citySum.value !== provinceTotal.value,
)

const hasData = computed(() => props.drilldown !== null)
const filterText = computed(() => {
  const parts = Object.entries(props.filters).filter(([, v]) => v !== null && v !== '')
  return parts.length ? parts.map(([k, v]) => `${k}=${v}`).join('、') : '未设置筛选条件'
})

function drill(): void {
  emit('drilldown', {
    region: props.province ?? props.drilldown?.province ?? '',
    filters: { ...props.filters },
  })
}
</script>

<template>
  <section class="drill">
    <header class="head">
      <h3 class="title">区域下钻（省 → 市）</h3>
      <button type="button" class="btn" @click="drill">查看市级拆分</button>
    </header>
    <p class="filters">下钻携带筛选条件：{{ filterText }}</p>

    <div v-if="loading" class="state">正在加载…</div>
    <div v-else-if="error" class="state state--error">加载失败：{{ error }}</div>
    <div v-else-if="!hasData" class="state" role="status">无符合条件数据</div>

    <template v-else>
      <p class="total">
        省级合计（{{ props.drilldown?.province }}）：<strong>{{ props.drilldown?.provinceTotal }}</strong>
      </p>

      <table v-if="cities.length" class="city-table">
        <thead>
          <tr>
            <th scope="col">城市</th>
            <th scope="col">需求数</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="city in cities" :key="city.city">
            <td>{{ city.city }}</td>
            <td>{{ city.valid ? city.value : city.raw || '不可计算' }}</td>
          </tr>
        </tbody>
      </table>
      <p v-else class="state" role="status">无符合条件数据</p>

      <div v-if="mismatch" class="warning" role="status">
        各市合计 {{ citySum }} 与省级合计 {{ provinceTotal }} 不一致；未做取整，也未静默取其一。
      </div>
      <div v-if="warnings.length" class="warning" role="status">
        <p v-for="(w, i) in warnings" :key="i">后端告警：{{ w }}</p>
      </div>
      <p v-if="singleNode" class="note">当前区域为单节点，后端未给出市级拆分，仅显示省级合计。</p>
      <p v-if="invalidCount" class="note">
        有 {{ invalidCount }} 个市级计数无法解析，未折算为零值，也不参与合计核对。
      </p>
    </template>
  </section>
</template>

<style scoped>
.drill {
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
}

.title {
  margin: 0;
  font-size: var(--ti-font-md);
  font-weight: 600;
  color: var(--ti-color-text);
}

.btn {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-primary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-1) var(--ti-space-3);
  cursor: pointer;
}

.filters,
.note {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.total {
  margin: var(--ti-space-3) 0;
  font-size: var(--ti-font-md);
  color: var(--ti-color-text-secondary);
}

.total strong {
  color: var(--ti-color-text);
  font-variant-numeric: tabular-nums;
}

.city-table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--ti-font-md);
}

.city-table th,
.city-table td {
  padding: var(--ti-space-2) var(--ti-space-3);
  text-align: left;
  border-bottom: 1px solid var(--ti-color-border);
}

.city-table th {
  font-weight: 600;
  color: var(--ti-color-text-secondary);
  background: var(--ti-color-bg-hover);
}

.state {
  padding: var(--ti-space-6) var(--ti-space-3);
  text-align: center;
  border-radius: var(--ti-radius-sm);
  color: var(--ti-color-text-disabled);
  font-size: var(--ti-font-sm);
}

.state--error {
  color: var(--ti-color-danger-text);
  background: var(--ti-color-danger-bg);
}

.warning {
  margin-top: var(--ti-space-3);
  padding: var(--ti-space-2) var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-warning-bg);
  color: var(--ti-color-warning-text);
  font-size: var(--ti-font-sm);
}

.warning p {
  margin: 0;
}
</style>
