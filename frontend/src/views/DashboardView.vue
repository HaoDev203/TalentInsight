<script setup lang="ts">
import { computed } from 'vue'
import BaseChart from '@/components/BaseChart.vue'
import { useFilterStore } from '@/stores/filter'

/**
 * 数据看板（tasks 1.5.4 / plan 6.3 第 1 行）。
 *
 * <p>骨架期这里只做两件事：验证 `BaseChart` 的「空态 / 不可计算态」两种渲染路径，
 * 以及把筛选态接到 `useFilterStore`。真实指标在 Phase 6 接 `metrics/batch`。
 *
 * <p><b>「不可计算」必须显示原因而不是 0</b>（AC-17）：这是本项目最容易被做错的一处，
 * 所以骨架期就把它摆在首屏，让后面每个做图表的人都照着这个形态实现。
 */
const filter = useFilterStore()

/** 演示用：无筛选时口径不成立（分母为 0），因此不可计算 */
const hasFilter = computed(() => Boolean(filter.state.startDate && filter.state.endDate))

const coverage = computed(() => (hasFilter.value ? 0.62 : null))
const coverageReason = computed(() =>
  hasFilter.value ? null : '所选时间范围内没有采集记录，无法计算课程覆盖率',
)
</script>

<template>
  <section class="dashboard">
    <header class="head">
      <h2 class="title">数据看板</h2>
      <p class="subtitle">首屏口径与顶部时间窗联动；未选时间范围时部分指标不可计算。</p>
    </header>

    <div class="cards">
      <article class="card">
        <p class="card-label">岗位需求总数</p>
        <p class="card-value">{{ hasFilter ? '1,284' : '—' }}</p>
        <p class="card-note">{{ hasFilter ? '按自然月去重后计数' : '请选择时间范围' }}</p>
      </article>

      <article class="card">
        <p class="card-label">覆盖企业数</p>
        <p class="card-value">{{ hasFilter ? '96' : '—' }}</p>
        <p class="card-note">{{ hasFilter ? '赛道已判定企业计入' : '请选择时间范围' }}</p>
      </article>

      <article class="card">
        <p class="card-label">课程覆盖率</p>
        <!-- 不可计算时显示原因，绝不显示 0 -->
        <p class="card-value">{{ coverage === null ? '不可计算' : `${Math.round(coverage * 100)}%` }}</p>
        <p class="card-note">{{ coverageReason ?? '知识技能点覆盖率（D-32）' }}</p>
      </article>
    </div>

    <BaseChart :value="coverage" :reason="coverageReason" :height="300">
      <template #title>覆盖率随月份变化</template>
      <template #caliber>口径版本：v0.19</template>
    </BaseChart>
  </section>
</template>

<style scoped>
.head {
  margin-bottom: var(--ti-space-4);
}

.title {
  font-size: var(--ti-font-xl);
}

.subtitle {
  margin: 2px 0 0;
  color: var(--ti-color-text-secondary);
  font-size: var(--ti-font-sm);
}

.cards {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: var(--ti-space-4);
  margin-bottom: var(--ti-space-4);
}

.card {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
}

.card-label {
  margin: 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.card-value {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-2xl);
  font-weight: 600;
  line-height: var(--ti-line-tight);
}

.card-note {
  margin: var(--ti-space-1) 0 0;
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-disabled);
}
</style>
