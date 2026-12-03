<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { listParams } from '@/api/system'
import type { ParamVO } from '@/types/api.generated'
import { useAsync } from '@/composables/useAsync'

/**
 * 参数与字典（tasks 6.11.5 / SCN-03 / REQ-10 / AC-45 / AC-46 / OI-07 / OI-11）。
 *
 * <p><b>本期只读，写入端点缺失登记 P-66。</b>`ParamController` 只有 `GET /system/params`；
 * `PUT /system/params` 有意不做（P-66 ⑤）：写入要同时解决「谁确认的」「何时生效」「变更留痕」，
 * `sys_param_history` 已被 DB-CUT-15 裁掉，留痕归后续阶段的 `@AuditLog` 切面。
 * 本页不渲染可编辑表单、不发写请求、不把「保存」做成前端假成功。
 *
 * <p><b>keys 必填。</b>后端不给键就读全表会被 40001（「一次拖走所有口径」的入口）。
 * 这里按 `R__seed.sql` 里<b>有消费方</b>的 4 个键显式传入，不折成读全表、不预填建议值。
 *
 * <p><b>待确认必须可核对。</b>`isConfirmed=false` 显示「待确认」并注明不得作为验收依据
 * （plan 11.4 / AC-46）；`value` 为 NULL 时原样显示「未设置」，不折成 0——0 是合法取值，
 * 折成 0 会被读成「已确认且为 0」，当场把 AC-46 打穿（4.7.4 判据）。
 */
const PARAM_KEYS: { key: string; label: string; note: string }[] = [
  { key: 'demand.validity_days', label: '发布帖有效期天数', note: 'OI-07 / BI-06；未确认前按「未判定」处理' },
  { key: 'met07.weight.freq', label: 'MET-07 热度权重 · 需求频次', note: 'OI-11；建议值 50%，非验收基准' },
  { key: 'met07.weight.salary', label: 'MET-07 热度权重 · 薪资溢价', note: 'OI-11；建议值 20%，非验收基准' },
  { key: 'met07.weight.growth', label: 'MET-07 热度权重 · 需求增速', note: 'OI-11；建议值 30%，非验收基准' },
]

const params = useAsync<ParamVO[]>((signal) => listParams(PARAM_KEYS.map((item) => item.key), signal))
const state = params.state

const rows = computed(() => state.value.data ?? [])
const missingKeys = computed(() =>
  PARAM_KEYS.filter((item) => !rows.value.some((row) => row.key === item.key)).map((item) => item.key),
)
const unconfirmedCount = computed(() => rows.value.filter((row) => row.isConfirmed !== true).length)

function load(): void {
  void params.run()
}

onMounted(load)

function valueText(row: ParamVO): string {
  // 生成类型是 string，但后端对未确认参数下发 NULL（4.7.4）；先转 unknown 再判空，不折成 0
  const value: unknown = row.value
  return value === null || value === undefined || value === '' ? '未设置（NULL）' : String(value)
}
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">参数与字典</h2>
      <p class="subtitle">
        只读查看参数与确认状态；未确认参数标「待确认」，不得作为验收依据。写入端点缺失（P-66）。
      </p>
    </header>

    <section class="notice">
      <p class="notice-title">写入端点缺失 · P-66</p>
      <p class="notice-text">
        <code>PUT /system/params</code> 未实现：参数变更要同时解决确认人、生效时间与变更留痕，
        <code>sys_param_history</code> 已裁撤，留痕归后续阶段的审计切面。本页只读。
      </p>
      <p class="hint">
        因此 6.11.5 的「改热度权重后看板数值变化」无法联调，登记偏差；本页不渲染编辑表单、
        不提供保存动作、不预填建议值冒充已确认。
      </p>
      <button type="button" class="btn" disabled>保存参数变更（不可用）</button>
    </section>

    <section class="section">
      <div class="section-head">
        <h3 class="section-title">参数清单</h3>
        <button type="button" class="btn" :disabled="state.loading" @click="load">刷新</button>
      </div>
      <p class="hint">
        按 <code>GET /system/params?keys=…</code> 查询，<code>keys</code> 必填；
        本页显式传入 <code>R__seed.sql</code> 的 4 个有消费方的键，不读全表。
        仅系统管理员可访问，其余角色由服务端返回 40301。
      </p>

      <p v-if="state.loading" class="state">正在读取参数…</p>
      <p v-else-if="state.error" class="state state--error">
        参数加载失败：{{ state.error }}
        <button type="button" class="btn-link" @click="load">重试</button>
      </p>
      <template v-else>
        <p v-if="rows.length === 0" class="state state--empty">
          本次按键查询未返回任何参数。空结果只表示没有匹配记录，不补占位行、不推断「参数不存在」。
        </p>
        <table v-else class="param-table">
          <thead>
            <tr>
              <th scope="col">参数键</th>
              <th scope="col">含义 / 来源</th>
              <th scope="col">当前值</th>
              <th scope="col">确认状态</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in rows" :key="row.key">
              <td><code>{{ row.key }}</code></td>
              <td>
                {{ PARAM_KEYS.find((item) => item.key === row.key)?.label || '未登记的参数键（原样回显）' }}
                <span class="cell-note">{{ PARAM_KEYS.find((item) => item.key === row.key)?.note || '' }}</span>
              </td>
              <td>{{ valueText(row) }}</td>
              <td>
                <span v-if="row.isConfirmed === true" class="badge badge--success">已确认</span>
                <span v-else class="badge badge--warning">待确认 · 不得作为验收依据</span>
              </td>
            </tr>
          </tbody>
        </table>

        <p v-if="rows.length" class="summary">
          共 {{ rows.length }} 项，其中待确认 {{ unconfirmedCount }} 项；待确认项不得作为验收依据（plan 11.4 / AC-46）。
        </p>
        <p v-if="missingKeys.length" class="state state--empty">
          以下键本次未返回，不补占位行：<code>{{ missingKeys.join('、') }}</code>。
          可能是键未播种或键名已变更，请核对 <code>R__seed.sql</code>，不以默认值补齐。
        </p>
      </template>
    </section>

    <section class="section">
      <h3 class="section-title">口径说明</h3>
      <ul class="list">
        <li><code>demand.validity_days</code>：发布帖有效期天数（OI-07）；未确认前 BI-06 按「未判定」处理。</li>
        <li><code>met07.weight.freq / salary / growth</code>：MET-07 三项权重（OI-11）；spec 11.4 的 50/20/30 是建议值，非验收基准。</li>
        <li>value 的 NULL 语义原样下发：显示「未设置」而不是 0，0 是合法取值。</li>
        <li>本页不展示已撤裁的 <code>forecast.cron</code> 与旧权重键 <code>recency / skill</code>（R__seed.sql 已删除）。</li>
      </ul>
    </section>
  </section>
</template>

<style scoped>
.page {
  max-width: var(--ti-content-max-width);
}

.head {
  margin-bottom: var(--ti-space-4);
}

.title {
  margin: 0;
  font-size: var(--ti-font-xl);
}

.subtitle,
.hint {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.notice {
  margin-bottom: var(--ti-space-4);
  padding: var(--ti-space-4);
  border-left: 3px solid var(--ti-color-warning);
  border-radius: var(--ti-radius-md);
  background: var(--ti-color-warning-bg);
}

.notice-title {
  margin: 0 0 var(--ti-space-2);
  font-size: var(--ti-font-lg);
  font-weight: 600;
  color: var(--ti-color-warning-text);
}

.notice-text {
  margin: 0;
  font-size: var(--ti-font-md);
  color: var(--ti-color-warning-text);
}

.notice .hint {
  color: var(--ti-color-warning-text);
}

.section {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
  margin-bottom: var(--ti-space-4);
}

.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
}

.section-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.btn {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-primary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-3);
  cursor: pointer;
}

.btn:disabled {
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-hover);
  border-color: var(--ti-color-border);
  cursor: not-allowed;
}

.btn-link {
  font: inherit;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-primary);
  background: transparent;
  border: 0;
  padding: 0 var(--ti-space-1);
  text-decoration: underline;
  cursor: pointer;
}

.state,
.summary {
  margin: var(--ti-space-3) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.state--error {
  color: var(--ti-color-danger-text);
}

.state--empty {
  color: var(--ti-color-text-disabled);
}

.param-table {
  width: 100%;
  border-collapse: collapse;
  margin-top: var(--ti-space-3);
  font-size: var(--ti-font-sm);
}

.param-table th,
.param-table td {
  padding: var(--ti-space-2) var(--ti-space-3);
  border-bottom: 1px solid var(--ti-color-border);
  text-align: left;
  color: var(--ti-color-text);
  vertical-align: top;
}

.param-table th {
  background: var(--ti-color-bg-hover);
  font-weight: 600;
  color: var(--ti-color-text-secondary);
}

.cell-note {
  display: block;
  margin-top: var(--ti-space-1);
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-disabled);
}

.badge {
  display: inline-block;
  padding: 1px var(--ti-space-2);
  border-radius: var(--ti-radius-sm);
  font-size: var(--ti-font-xs);
  font-weight: 600;
}

.badge--success { background: var(--ti-color-success-bg); color: var(--ti-color-success-text); }
.badge--warning { background: var(--ti-color-warning-bg); color: var(--ti-color-warning-text); }

.list {
  margin: var(--ti-space-3) 0 0;
  padding-left: 18px;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.list li {
  margin-bottom: var(--ti-space-2);
}

code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--ti-font-xs);
  background: var(--ti-color-bg-hover);
  padding: 1px 4px;
  border-radius: var(--ti-radius-sm);
}
</style>
