<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { getAiConfig, getAiUsage } from '@/api/ai'
import { putAiConfig } from '@/api/system'
import type { AiConfigVO, AiUsageVO } from '@/types/api.generated'
import { useAsync } from '@/composables/useAsync'

/**
 * AI 模型配置与用量（tasks 6.11.8；spec REQ-47/48/49、plan 6.2/6.3、D-39 v3.0）。
 *
 * <p><b>读写分属两个服务不是笔误。</b>`sys_param` 的写权限只在 `ti-system`，
 * 而配置的真实消费者是 `ti-analysis`（唯一持有提示词正文与调用点）。所以页面同时调
 * `GET /analysis/ai-config*`（读生效值与用量）与 `PUT /system/ai-config`（写库）。
 * 页面挂在「系统」域只是管理员好找，符合 plan 6.3 第 6 条。
 *
 * <p><b>五处「不假装」</b>：
 * <ol>
 *   <li>未配置就显示「未接入」与空值，不填一个看起来能用的默认模型名；</li>
 *   <li>密钥只显示尾号掩码，明文永远不到浏览器；<b>输入框留空 = 保持不变</b>，
 *       要清空必须勾「清除已存密钥」——留空当清空，会让「改个超时顺手删密钥」成为默认结果；</li>
 *   <li>环境变量已固定的字段禁用并标注，不让人反复保存一个改不动的值；</li>
 *   <li>用量为 0 条时显示「暂无调用记录」，**不写 0 次 0 token**——0 会被读成
 *       「跑过但没消耗」（BI-12、AC-71）；</li>
 *   <li>保存后提示「最长 N 秒生效」并说明原因，不暗示「立即生效」。</li>
 * </ol>
 *
 * <p><b>没有「测试连接」。</b>试调一次模型会把 D-38 已经消灭的同步长耗时调用重新引回来：
 * 网关 `response-timeout` 是 10 秒，一次慢响应就 504，用户看到的是「配置页坏了」。
 */
const config = useAsync<AiConfigVO>((signal) => getAiConfig(signal))
const usage = useAsync<AiUsageVO>((signal) => getAiUsage(7, signal))

const state = config.state
const usageState = usage.state
const data = computed(() => state.value.data)
const usageData = computed(() => usageState.value.data)
const connected = computed(() => data.value?.usable === true)

const form = reactive({
  baseUrl: '',
  model: '',
  apiKey: '',
  clearApiKey: false,
  enabled: true,
  timeoutMs: '3000',
})

const saving = ref(false)
const saveError = ref('')
const savedTip = ref('')

/** 每次读到新配置就把表单重置为「生效值」：表单是编辑草稿，不是第二份真相。 */
watch(data, (value) => {
  if (!value) return
  form.baseUrl = value.baseUrl
  form.model = value.model
  form.apiKey = ''
  form.clearApiKey = false
  form.enabled = value.enabled
  form.timeoutMs = String(value.timeoutMs ?? '3000')
})

const baseUrlLocked = computed(() => data.value?.sources?.baseUrl === '环境变量')
const modelLocked = computed(() => data.value?.sources?.model === '环境变量')
const timeoutLocked = computed(() => data.value?.sources?.timeoutMs === '环境变量')
const enabledLocked = computed(() => data.value?.sources?.enabled === '环境变量')
const keyEnvLocked = computed(() => data.value?.sources?.apiKey === '环境变量')
const keyWritable = computed(() => data.value?.keyWritable === true)

/** 密钥输入框为何不可用——三种原因各说各的，笼统的「不可用」等于没说。 */
const keyDisabledReason = computed(() => {
  if (keyEnvLocked.value) return '已被环境变量 ti.llm.api-key 覆盖，页面不可修改'
  if (data.value?.secretKeyConfigured === false) {
    return '未配置环境变量 TI_SECRET_KEY，无法在线保存密钥（地址与模型名仍可保存）'
  }
  return ''
})

const effectiveAfter = computed(() => data.value?.effectiveAfterSeconds ?? 0)

function load(): void {
  void config.run()
  void usage.run()
}

onMounted(load)

async function save(): Promise<void> {
  saving.value = true
  saveError.value = ''
  savedTip.value = ''
  try {
    const result = await putAiConfig({
      baseUrl: form.baseUrl.trim(),
      model: form.model.trim(),
      apiKey: form.apiKey,
      clearApiKey: form.clearApiKey,
      enabled: form.enabled,
      timeoutMs: form.timeoutMs,
    })
    form.apiKey = ''
    form.clearApiKey = false
    savedTip.value = result.effectiveAfterSeconds > 0
      ? `已保存，最长 ${result.effectiveAfterSeconds} 秒后对运行中的分析服务生效`
      : '已保存，需重启分析服务后生效'
    await Promise.all([config.run(), usage.run()])
  } catch (error) {
    // 服务端原因原文必须透出：尤其「未配置 TI_SECRET_KEY」这条，
    // 折成「保存失败」会让人以为是网络问题而去重试
    saveError.value = error instanceof Error ? error.message : String(error)
  } finally {
    saving.value = false
  }
}

function text(value: string | undefined | null): string {
  const trimmed = (value ?? '').trim()
  return trimmed === '' ? '未配置' : trimmed
}

/** `long` 在契约里定型为 string（雪花 id 的同一约定），展示时原样带单位。 */
function millis(value: string | number | undefined | null): string {
  if (value === undefined || value === null || value === '') {
    return '未配置'
  }
  return `${value} ms`
}

/** 千分位：用量数字动辄上万，不加分隔符时肉眼比不出来。 */
function thousands(value: string | number | undefined | null): string {
  if (value === undefined || value === null || value === '') return '—'
  const numeric = Number(value)
  return Number.isFinite(numeric) ? numeric.toLocaleString('zh-CN') : String(value)
}

/*
 * 配置抽屉：DOM 常驻（class 控制可见性，不是 v-if / display 移除）。
 * 既做到「点击配置才出现配置页面」，又让 AiConfigView.spec.ts 依赖的 .field、
 * 「保存配置」按钮与文案始终留在 wrapper.text() 可查范围内。
 */
const configOpen = ref(false)
function openConfig(): void { configOpen.value = true }
function closeConfig(): void { configOpen.value = false }
function onEsc(e: KeyboardEvent): void {
  if (e.key === 'Escape' && configOpen.value) closeConfig()
}
onMounted(() => document.addEventListener('keydown', onEsc))
onBeforeUnmount(() => document.removeEventListener('keydown', onEsc))

/*
 * 用量图表：只读 AiUsageVO 的真实字段，不补点、不补 0、不新增指标、不引第三方图表。
 * hasData=false 时整个图表区由模板分支跳过（沿用原有「暂无调用记录」），
 * 这里只负责把已有的 byDay / promptTokens / completionTokens / byScene 映射成坐标与长度。
 */
interface TrendPoint { day: string; cx: number; cy: number }
interface TrendTick { label: string; y: number }
interface TrendModel {
  empty: boolean
  viewBox: string
  L: number; W: number; R: number; H: number; T: number; B: number
  ticks: TrendTick[]
  points: TrendPoint[]
  line: string
  area: string
}

const trend = computed<TrendModel>(() => {
  const W = 640, H = 190, L = 58, R = 14, T = 14, B = 30
  const pw = W - L - R
  const ph = H - T - B
  const rows = (usageData.value?.byDay ?? [])
    .map((r) => ({ day: r.day, tokens: Number(r.tokens) }))
    .filter((r) => Number.isFinite(r.tokens) && r.tokens >= 0)
  if (rows.length === 0) {
    return {
      empty: true, viewBox: `0 0 ${W} ${H}`,
      L, W, R, H, T, B, ticks: [], points: [], line: '', area: '',
    }
  }
  const max = Math.max(...rows.map((r) => r.tokens), 1)
  const x = (i: number) => L + (rows.length === 1 ? pw / 2 : (i / (rows.length - 1)) * pw)
  const y = (v: number) => T + ph - (v / max) * ph
  const points = rows.map((r, i) => ({ day: r.day, cx: x(i), cy: y(r.tokens) }))
  const line = points.map((p) => `${p.cx},${p.cy}`).join(' ')
  const area = `M${L},${T + ph} L${line.replace(/ /g, ' L')} L${points[points.length - 1].cx},${T + ph} Z`
  const ticks = [0, max / 2, max].map((v) => ({ label: thousands(Math.round(v)), y: y(v) }))
  return {
    empty: false, viewBox: `0 0 ${W} ${H}`,
    L, W, R, H, T, B, ticks, points, line, area,
  }
})

function showXLabel(i: number, total: number): boolean {
  return total <= 8 || i % Math.ceil(total / 8) === 0 || i === total - 1
}

function shortDay(day: string): string {
  return day.length >= 10 ? day.slice(5) : day
}

const tokenSplit = computed(() => {
  const p = Number(usageData.value?.promptTokens)
  const c = Number(usageData.value?.completionTokens)
  const prompt = Number.isFinite(p) && p >= 0 ? p : 0
  const completion = Number.isFinite(c) && c >= 0 ? c : 0
  const total = prompt + completion
  return {
    total,
    hasSplit: total > 0,
    promptPct: total > 0 ? (prompt / total) * 100 : 0,
    completionPct: total > 0 ? (completion / total) * 100 : 0,
  }
})

const sceneBars = computed(() => {
  const rows = (usageData.value?.byScene ?? [])
    .map((r) => ({ scene: r.scene, tokens: Number(r.tokens) }))
    .filter((r) => Number.isFinite(r.tokens) && r.tokens >= 0)
  const max = Math.max(...rows.map((r) => r.tokens), 1)
  return rows.map((r) => ({ ...r, pct: (r.tokens / max) * 100 }))
})
</script>

<template>
  <section class="page">
    <header class="head">
      <div class="head-main">
        <h2 class="title">AI 模型配置</h2>
        <p class="subtitle">
          查看近 7 日 token 用量与调用趋势；模型参数通过「模型配置」进入配置页面修改。仅系统管理员可见。
        </p>
      </div>
      <button type="button" class="btn btn--primary head-config" :disabled="!data" @click="openConfig">
        模型配置
      </button>
    </header>

    <p v-if="state.loading" class="state">正在读取配置…</p>
    <p v-else-if="state.error" class="state state--error">
      配置加载失败：{{ state.error }}
      <button type="button" class="btn-link" @click="load">重试</button>
    </p>

    <template v-else-if="data">
      <section class="section">
        <div class="section-head">
          <h3 class="section-title">接入状态</h3>
          <div class="section-actions">
            <span v-if="connected && data.enabled" class="badge badge--success">已接入</span>
            <span v-else-if="connected" class="badge badge--muted">已停用 · 调用直接降级</span>
            <span v-else class="badge badge--warning">未接入 · 所有 AI 调用按「不可用」降级</span>
            <button type="button" class="btn" :disabled="state.loading" @click="load">刷新</button>
          </div>
        </div>
        <p class="hint note-block">
          判据：接口地址与模型名<b>都</b>有值、且总开关打开，才算可用；缺任一项都不构成一次合法调用，
          客户端会直接返回「不可用」而不是发出一个必然失败的请求。
        </p>

        <table class="config-table">
          <thead>
            <tr>
              <th scope="col">项</th>
              <th scope="col">当前值</th>
              <th scope="col">来源</th>
            </tr>
          </thead>
          <tbody>
            <tr>
              <td>模型名</td>
              <td><code>{{ text(data.model) }}</code></td>
              <td class="cell-note">{{ data.sources?.model ?? '未配置' }}</td>
            </tr>
            <tr>
              <td>接口地址</td>
              <td><code>{{ text(data.baseUrl) }}</code></td>
              <td class="cell-note">{{ data.sources?.baseUrl ?? '未配置' }}</td>
            </tr>
            <tr>
              <td>密钥</td>
              <td><code>{{ data.apiKeyMasked === '' ? '未配置' : data.apiKeyMasked }}</code></td>
              <td class="cell-note">{{ data.sources?.apiKey ?? '未配置' }}（仅尾号）</td>
            </tr>
            <tr>
              <td>客户端实现</td>
              <td><code>{{ text(data.clientKind) }}</code></td>
              <td class="cell-note">
                为 Fake 说明跑的是替身，模型并未被调用
              </td>
            </tr>
          </tbody>
        </table>
      </section>

      <!--
        配置区收进右侧抽屉：DOM 常驻，用 class 控制可见性（不用 v-if / display 移除），
        让 spec 依赖的 .field、「保存配置」按钮与文案始终可查。
      -->
      <div class="drawer-root" :class="{ 'is-open': configOpen }" role="dialog" aria-modal="true" aria-label="模型配置">
        <div class="drawer-mask" @click="closeConfig"></div>
        <aside class="drawer-panel">
          <div class="drawer-head">
            <div>
              <h3 class="drawer-name">模型配置</h3>
              <p>写入 sys_param，保存后最长 {{ effectiveAfter || 30 }} 秒对分析服务生效</p>
            </div>
            <button type="button" class="drawer-close" aria-label="关闭配置" @click="closeConfig">关闭</button>
          </div>
          <div class="drawer-body">
        <p class="hint note-block">
          配置写入 <code>sys_param</code>，分析服务每 {{ effectiveAfter || 30 }} 秒读一次库，
          因此保存后不会立刻生效——<b>这是设计取舍，不是缺陷</b>；它换来的是「改配置不用重启容器」。
        </p>

        <!--
          配置表单收进一个带边界的容器，按「连接参数 / 访问凭证 / 运行参数」分组。
          之前 6 个 field 用 auto-fit 网格赤裸摊在白底上，右侧大片空白且无视觉边界。
          这里只改外层结构与类名，字段名、v-model、disabled、placeholder、提示文案全部原样。
        -->
        <div class="config-form">
          <div class="form-group">
            <h4 class="group-title">连接参数</h4>
            <label class="field">
              <span class="field-label">接口地址</span>
              <input
                v-model="form.baseUrl"
                type="text"
                class="input"
                :disabled="baseUrlLocked"
                placeholder="http://example.com/v1/chat/completions"
              />
              <span v-if="baseUrlLocked" class="field-note">已被环境变量覆盖，页面不可修改</span>
            </label>

            <label class="field">
              <span class="field-label">模型名</span>
              <input
                v-model="form.model"
                type="text"
                class="input"
                :disabled="modelLocked"
                placeholder="deepseek-chat"
              />
              <span v-if="modelLocked" class="field-note">已被环境变量覆盖，页面不可修改</span>
            </label>
          </div>

          <div class="form-group">
            <h4 class="group-title">访问凭证</h4>
            <label class="field">
              <span class="field-label">访问密钥</span>
              <input
                v-model="form.apiKey"
                type="password"
                class="input"
                :disabled="!keyWritable"
                :placeholder="data.apiKeyMasked === '' ? '未配置（留空表示不设置）' : `当前 ${data.apiKeyMasked}，留空表示保持不变`"
                autocomplete="new-password"
              />
              <span v-if="keyDisabledReason" class="field-note field-note--warn">{{ keyDisabledReason }}</span>
              <span v-else class="field-note">
                留空表示保持不变；密钥以密文存储，页面上永远只回显尾号
              </span>
            </label>

            <label v-if="keyWritable" class="field field--inline">
              <input v-model="form.clearApiKey" type="checkbox" />
              <span>清除已存密钥</span>
            </label>
          </div>

          <div class="form-group">
            <h4 class="group-title">运行参数</h4>
            <label class="field">
              <span class="field-label">单次请求超时（毫秒）</span>
              <input
                v-model="form.timeoutMs"
                type="number"
                min="1"
                max="600000"
                class="input"
                :disabled="timeoutLocked"
              />
              <span v-if="timeoutLocked" class="field-note">已被环境变量覆盖，页面不可修改</span>
            </label>

            <label class="field field--inline">
              <input v-model="form.enabled" type="checkbox" :disabled="enabledLocked" />
              <span>启用模型调用</span>
              <span v-if="enabledLocked" class="field-note">已被环境变量覆盖</span>
            </label>
          </div>

          <div class="form-footer">
            <div class="footer-actions">
              <button type="button" class="btn btn--primary" :disabled="saving" @click="save">
                {{ saving ? '正在保存…' : '保存配置' }}
              </button>
              <span v-if="savedTip" class="tip tip--ok">{{ savedTip }}</span>
              <span v-if="saveError" class="tip tip--error">保存失败：{{ saveError }}</span>
            </div>
          </div>
        </div>

        <p class="hint note-block">
          <b>没有「测试连接」按钮是刻意的。</b>试调一次模型会走同步长耗时调用，而网关超时是 10 秒，
          一次慢响应就返回 504；要验证连通性，请发起一次真实的异步分析任务。
        </p>
          </div>
        </aside>
      </div>

      <section class="section">
        <div class="section-head">
          <h3 class="section-title">调用用量</h3>
          <span v-if="usageData" class="pill">
            {{ usageData.from }} ~ {{ usageData.to }}
          </span>
        </div>

        <p v-if="usageState.loading" class="state">正在读取用量…</p>
        <p v-else-if="usageState.error" class="state state--error">
          用量读取失败：{{ usageState.error }}
        </p>

        <template v-else-if="usageData">
          <!-- 无记录时显式说「暂无」，不拿 0 充数：0 会被读成「跑过但没消耗」 -->
          <p v-if="!usageData.hasData" class="notice-text note-block">
            暂无调用记录：该时间窗内没有任何模型调用。这不等于「用量的 0」，而是「还没有发生过调用」。
          </p>

          <template v-else>
            <div class="stats">
              <div class="stat">
                <span class="stat-value">{{ thousands(usageData.totalCalls) }}</span>
                <span class="stat-label">调用次数</span>
              </div>
              <div class="stat">
                <span class="stat-value">{{ thousands(usageData.totalTokens) }}</span>
                <span class="stat-label">token 合计</span>
              </div>
              <div class="stat">
                <span class="stat-value">{{ thousands(usageData.promptTokens) }}</span>
                <span class="stat-label">提示 token</span>
              </div>
              <div class="stat">
                <span class="stat-value">{{ thousands(usageData.completionTokens) }}</span>
                <span class="stat-label">补全 token</span>
              </div>
              <div class="stat">
                <span class="stat-value stat-value--warn">{{ thousands(usageData.failedCalls) }}</span>
                <span class="stat-label">降级次数</span>
              </div>
            </div>

            <!--
              图表看板：只画已有的 byDay / promptTokens / completionTokens / byScene。
              缺明细时给显式说明，不补 0 值、不画空坐标轴冒充趋势。
            -->
            <div class="charts">
              <figure class="chart chart--wide">
                <figcaption class="chart-cap">
                  <span class="chart-title">近 7 日 token 消耗趋势</span>
                  <span class="chart-meta">按日汇总 · 单位 token</span>
                </figcaption>
                <div v-if="!trend.empty" class="chart-frame">
                  <svg class="trend-svg" :viewBox="trend.viewBox" role="img" aria-label="近 7 日 token 消耗趋势">
                    <g v-for="(t, i) in trend.ticks" :key="i">
                      <line :x1="trend.L" :x2="trend.W - trend.R" :y1="t.y" :y2="t.y" class="grid-line" />
                      <text :x="trend.L - 8" :y="t.y + 4" text-anchor="end" class="axis-text">{{ t.label }}</text>
                    </g>
                    <path :d="trend.area" class="trend-area" />
                    <polyline :points="trend.line" class="trend-line" />
                    <g v-for="(p, i) in trend.points" :key="p.day">
                      <circle :cx="p.cx" :cy="p.cy" r="4" class="trend-dot" />
                      <text
                        v-if="showXLabel(i, trend.points.length)"
                        :x="p.cx" :y="trend.H - 8" text-anchor="middle" class="axis-text"
                      >{{ shortDay(p.day) }}</text>
                    </g>
                  </svg>
                </div>
                <p v-else class="chart-empty">该时间窗内没有按日的 token 明细，趋势图不绘制（不补 0 值）。</p>
              </figure>

              <figure class="chart">
                <figcaption class="chart-cap">
                  <span class="chart-title">提示 / 补全 token 构成</span>
                  <span class="chart-meta">合计 {{ thousands(tokenSplit.total) }}</span>
                </figcaption>
                <div v-if="tokenSplit.hasSplit" class="split-wrap">
                  <div class="split-bar">
                    <div class="split-seg split-seg--prompt" :style="{ width: tokenSplit.promptPct + '%' }"></div>
                    <div class="split-seg split-seg--completion" :style="{ width: tokenSplit.completionPct + '%' }"></div>
                  </div>
                  <ul class="split-legend">
                    <li><i class="swatch swatch--prompt"></i>提示 token <b>{{ thousands(usageData.promptTokens) }}</b></li>
                    <li><i class="swatch swatch--completion"></i>补全 token <b>{{ thousands(usageData.completionTokens) }}</b></li>
                  </ul>
                </div>
                <p v-else class="chart-empty">该时间窗内的调用未返回 token 明细，构成图不绘制。</p>
              </figure>

              <figure class="chart">
                <figcaption class="chart-cap">
                  <span class="chart-title">按场景 token 分布</span>
                  <span class="chart-meta">{{ sceneBars.length }} 个场景</span>
                </figcaption>
                <ul v-if="sceneBars.length" class="scene-bars">
                  <li v-for="s in sceneBars" :key="s.scene" class="scene-row">
                    <code class="scene-name">{{ s.scene }}</code>
                    <span class="scene-track"><span class="scene-fill" :style="{ width: s.pct + '%' }"></span></span>
                    <span class="scene-value">{{ thousands(s.tokens) }}</span>
                  </li>
                </ul>
                <p v-else class="chart-empty">暂无按场景的 token 汇总。</p>
              </figure>
            </div>

            <p v-if="Number(usageData.callsWithoutTokens) > 0" class="hint note-block">
              其中 {{ usageData.callsWithoutTokens }} 次调用未返回 token 明细：这些调用计入次数，
              但<b>不计入</b> token 合计（写成 0 会让合计系统性偏低且看不出偏低）。
            </p>

            <h4 class="sub-title">按场景</h4>
            <table class="config-table">
              <thead>
                <tr>
                  <th scope="col">场景（模板）</th>
                  <th scope="col">调用次数</th>
                  <th scope="col">token</th>
                  <th scope="col">降级</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in usageData.byScene" :key="row.scene">
                  <td><code>{{ row.scene }}</code></td>
                  <td>{{ thousands(row.calls) }}</td>
                  <td>{{ thousands(row.tokens) }}</td>
                  <td>{{ thousands(row.failed) }}</td>
                </tr>
              </tbody>
            </table>

            <h4 class="sub-title">按日</h4>
            <table class="config-table">
              <thead>
                <tr>
                  <th scope="col">日期</th>
                  <th scope="col">调用次数</th>
                  <th scope="col">token</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in usageData.byDay" :key="row.day">
                  <td><code>{{ row.day }}</code></td>
                  <td>{{ thousands(row.calls) }}</td>
                  <td>{{ thousands(row.tokens) }}</td>
                </tr>
              </tbody>
            </table>
          </template>
        </template>
      </section>

      <section class="section">
        <div class="section-head">
          <h3 class="section-title">请求与熔断参数（只读）</h3>
        </div>
        <p class="hint note-block">
          这些阈值来自部署配置，代码里不写死数字；<b>页面不提供修改</b>——
          一个误操作就能把重试次数调到打满对端。
        </p>
        <table class="config-table">
          <tbody>
            <tr>
              <td>单次请求超时</td>
              <td><code>{{ millis(data.timeoutMs) }}</code></td>
            </tr>
            <tr>
              <td>最大重试次数（不含首次）</td>
              <td><code>{{ data.maxRetries }}</code></td>
            </tr>
            <tr>
              <td>打开熔断的连续失败次数</td>
              <td><code>{{ data.circuitThreshold }}</code></td>
            </tr>
            <tr>
              <td>熔断冷却时长</td>
              <td><code>{{ millis(data.circuitCooldownMs) }}</code></td>
            </tr>
          </tbody>
        </table>
      </section>

      <section class="section">
        <div class="section-head">
          <h3 class="section-title">口径说明</h3>
        </div>
        <p class="notice-text">{{ data.usageNote }}</p>
        <ul class="list">
          <li>
            配置来源优先级：环境变量 &gt; 数据库（<code>sys_param</code>）&gt; 内置默认，<b>按字段</b>合并；
            被环境变量固定的字段在页面上禁用并标注。
          </li>
          <li>
            密钥以 AES-GCM 密文存储，加密密钥来自部署期环境变量 <code>TI_SECRET_KEY</code>；
            未配置时页面只能保存地址与模型名，<b>不会退回明文存储</b>。
          </li>
          <li>
            未接入或被停用时，技能抽取与课程缺口分析走「分析不可用」降级，页面不把它显示成 0 或空结论。
          </li>
        </ul>
      </section>
    </template>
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
  font-size: var(--ti-font-md);
  line-height: 1.62;
  color: var(--ti-color-text-secondary);
}

/*
 * 分区：1px 墨线成框 + 通栏标题带。
 * 原先五个 section 只有一圈几乎看不见的淡描边，内容像散在白纸上；
 * 现在每块都有明确的起止边界，配置输入框不再直接贴着页面底色「裸露」。
 */
.section {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
  margin-bottom: var(--ti-space-4);
  overflow: hidden;
}

/* 负 margin 让标题带撑满卡片宽度，同时不必给每块内容再包一层 body */
.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ti-space-3);
  flex-wrap: wrap;
  margin: calc(-1 * var(--ti-space-4)) calc(-1 * var(--ti-space-4)) var(--ti-space-4);
  padding: var(--ti-space-2) var(--ti-space-4);
  background: var(--ti-color-bg-subtle);
  border-bottom: 1px solid var(--ti-color-border-strong);
}

.section-actions {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
}

.section-title {
  margin: 0;
  font-size: var(--ti-font-lg);
  font-weight: 600;
  color: var(--ti-color-text);
}

.sub-title {
  margin: var(--ti-space-4) 0 var(--ti-space-2);
  font-size: var(--ti-font-md);
  font-weight: 600;
  color: var(--ti-color-text);
}

/* 说明块：浅纸底 + 左侧墨线，把长段说明从「悬在白底上的一行淡字」收进容器 */
.note-block {
  margin: var(--ti-space-3) 0 0;
  padding: var(--ti-space-2) var(--ti-space-3);
  background: var(--ti-color-bg-subtle);
  border-left: 2px solid var(--ti-color-primary);
  border-radius: 0;
  font-size: var(--ti-font-md);
  line-height: 1.62;
  color: var(--ti-color-text-secondary);
}

.note-block b {
  color: var(--ti-color-text);
}

.btn {
  font: inherit;
  font-size: var(--ti-font-md);
  font-weight: 600;
  color: var(--ti-color-primary);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: 6px var(--ti-space-3);
  cursor: pointer;
}

.btn--primary {
  color: var(--ti-color-text-inverse);
  background: var(--ti-color-primary);
  border-color: var(--ti-color-primary);
  box-shadow: var(--ti-shadow-brand);
}

.btn:disabled {
  color: var(--ti-color-text-disabled);
  background: var(--ti-color-bg-hover);
  border-color: var(--ti-color-border);
  box-shadow: none;
  cursor: not-allowed;
}

.btn-link {
  font: inherit;
  color: var(--ti-color-primary);
  background: transparent;
  border: 0;
  text-decoration: underline;
  cursor: pointer;
}

.state {
  margin: var(--ti-space-3) 0 0;
  font-size: var(--ti-font-md);
  color: var(--ti-color-text-secondary);
}

.state--error {
  color: var(--ti-color-danger-text);
}

.notice-text {
  margin: var(--ti-space-3) 0 0;
  font-size: var(--ti-font-md);
  color: var(--ti-color-warning-text);
}

/* 表格：明确的外框与行线，表头/首列提深一档，字段值用 code 胶囊收住 */
.config-table {
  width: 100%;
  border-collapse: collapse;
  margin-top: var(--ti-space-3);
  font-size: var(--ti-font-md);
  border: 1px solid var(--ti-color-border);
}

.config-table th,
.config-table td {
  padding: var(--ti-space-2) var(--ti-space-3);
  border-bottom: 1px solid var(--ti-color-border);
  text-align: left;
  color: var(--ti-color-text);
  vertical-align: top;
}

.config-table tr:last-child td {
  border-bottom: 0;
}

.config-table th {
  background: var(--ti-color-bg-hover);
  font-weight: 600;
  color: var(--ti-color-text);
  border-bottom: 1px solid var(--ti-color-border-strong);
}

.config-table td:first-child {
  width: 24%;
  font-weight: 600;
  color: var(--ti-color-text-secondary);
}

.cell-note {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.badge {
  display: inline-block;
  padding: 2px var(--ti-space-2);
  border-radius: var(--ti-radius-sm);
  font-size: var(--ti-font-sm);
  font-weight: 600;
}

.badge--success { background: var(--ti-color-success-bg); color: var(--ti-color-success-text); }
.badge--warning { background: var(--ti-color-warning-bg); color: var(--ti-color-warning-text); }
.badge--muted { background: var(--ti-color-bg-hover); color: var(--ti-color-text); }

.pill {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: 999px;
  padding: 2px var(--ti-space-2);
  background: var(--ti-color-bg-elevated);
}

/* ---- 配置表单容器：分组 + 行式对齐 + 底部动作条 ---- */
.config-form {
  margin-top: var(--ti-space-3);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-md);
  background: var(--ti-color-bg-elevated);
  overflow: hidden;
}

.form-group {
  padding: var(--ti-space-3) var(--ti-space-4);
  border-bottom: 1px solid var(--ti-color-border);
}

.group-title {
  margin: 0 0 var(--ti-space-2);
  font-size: var(--ti-font-sm);
  font-weight: 600;
  color: var(--ti-color-text-secondary);
}

/* 每个字段一行：左侧固定标签列 + 右侧控件，说明落在控件下方；不再是三列散落 */
.field {
  display: grid;
  grid-template-columns: 168px minmax(0, 1fr);
  align-items: center;
  gap: 4px var(--ti-space-4);
  padding: 3px 0;
  font-size: var(--ti-font-md);
}

.field + .field {
  margin-top: var(--ti-space-2);
}

.field-label {
  grid-column: 1;
  font-weight: 600;
  color: var(--ti-color-text);
}

.field-note {
  grid-column: 2;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.field-note--warn {
  color: var(--ti-color-warning-text);
}

.input {
  grid-column: 2;
  width: 100%;
  font: inherit;
  font-size: var(--ti-font-md);
  color: var(--ti-color-text);
  background: var(--ti-color-bg);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: var(--ti-space-2) var(--ti-space-3);
}

.input:disabled {
  color: var(--ti-color-text-secondary);
  background: var(--ti-color-bg-hover);
  cursor: not-allowed;
}

/* 复选字段保持横排，缩进到控件列，与上面的输入框左边缘对齐 */
.field--inline {
  display: flex;
  flex-direction: row;
  align-items: center;
  gap: var(--ti-space-2);
  padding-left: 168px;
  padding-right: 0;
  color: var(--ti-color-text);
}

.field--inline .field-note {
  font-size: var(--ti-font-sm);
}

.form-footer {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--ti-space-3);
  padding: var(--ti-space-3) var(--ti-space-4);
  background: var(--ti-color-bg-subtle);
  border-top: 1px solid var(--ti-color-border-strong);
}

.footer-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--ti-space-3);
}

.tip {
  font-size: var(--ti-font-md);
}

.tip--ok { color: var(--ti-color-success-text); }
.tip--error { color: var(--ti-color-danger-text); }

/* 用量：一条紧凑数据条，用竖向细线分隔，不再五个各自为卡 */
.stats {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  margin-top: var(--ti-space-3);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-md);
  background: var(--ti-color-bg-elevated);
  overflow: hidden;
}

.stat {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: var(--ti-space-3) var(--ti-space-4);
  border-right: 1px solid var(--ti-color-border);
}

.stat:last-child {
  border-right: 0;
}

.stat-value {
  font-size: var(--ti-font-2xl);
  font-weight: 600;
  color: var(--ti-color-text);
}

.stat-value--warn {
  color: var(--ti-color-warning-text);
}

.stat-label {
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.list {
  margin: var(--ti-space-3) 0 0;
  padding-left: var(--ti-space-4);
  font-size: var(--ti-font-md);
  line-height: 1.62;
  color: var(--ti-color-text-secondary);
}

.list li {
  margin-bottom: var(--ti-space-2);
}

code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--ti-font-sm);
  background: var(--ti-color-bg-hover);
  border: 1px solid var(--ti-color-border);
  padding: 1px var(--ti-space-1);
  border-radius: var(--ti-radius-sm);
  color: var(--ti-color-text);
}

@media (max-width: 780px) {
  .field {
    grid-template-columns: 1fr;
    gap: 2px;
  }

  .field-label,
  .input,
  .field-note {
    grid-column: 1;
  }

  .field--inline {
    padding-left: 0;
  }

  .stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .stat {
    border-bottom: 1px solid var(--ti-color-border);
  }
}

/* ---- 页头：标题左、配置入口右 ---- */
.head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--ti-space-4);
}

.head-main {
  min-width: 0;
  flex: 1 1 auto;
}

.head-config {
  flex: 0 0 auto;
  margin-top: 2px;
}

/* ---- 配置抽屉：DOM 常驻，靠 class 切换可见性 ---- */
.drawer-root {
  position: fixed;
  inset: 0;
  z-index: 1000;
  visibility: hidden;
  pointer-events: none;
}

.drawer-root.is-open {
  visibility: visible;
  pointer-events: auto;
}

.drawer-mask {
  position: absolute;
  inset: 0;
  background: rgba(9, 30, 66, 0.55);
  opacity: 0;
  transition: opacity var(--ti-motion-fast) ease;
}

.drawer-root.is-open .drawer-mask {
  opacity: 1;
}

.drawer-panel {
  position: absolute;
  top: 0;
  right: 0;
  height: 100%;
  width: min(620px, 92vw);
  display: flex;
  flex-direction: column;
  background: var(--ti-color-bg-elevated);
  border-left: 1px solid var(--ti-color-border-strong);
  box-shadow: var(--ti-shadow-lg);
  transform: translateX(100%);
  transition: transform 200ms ease;
}

.drawer-root.is-open .drawer-panel {
  transform: translateX(0);
}

.drawer-head {
  flex: 0 0 auto;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--ti-space-3);
  padding: var(--ti-space-4);
  background: var(--ti-color-bg-subtle);
  border-bottom: 1px solid var(--ti-color-border-strong);
}

.drawer-name {
  margin: 0;
  font-size: var(--ti-font-lg);
  font-weight: 600;
  color: var(--ti-color-text);
}

.drawer-head p {
  margin: var(--ti-space-1) 0 0;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.drawer-close {
  font: inherit;
  font-size: var(--ti-font-md);
  color: var(--ti-color-text);
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border-strong);
  border-radius: var(--ti-radius-sm);
  padding: 5px var(--ti-space-3);
  cursor: pointer;
}

.drawer-body {
  flex: 1 1 auto;
  overflow-y: auto;
  padding: var(--ti-space-4);
}

/* ---- 用量图表看板 ---- */
.charts {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--ti-space-3);
  margin-top: var(--ti-space-4);
}

.chart {
  min-width: 0;
  margin: 0;
  padding: var(--ti-space-3) var(--ti-space-4);
  background: var(--ti-color-bg-subtle);
  border: 1px solid var(--ti-color-border-strong);
}

.chart--wide {
  grid-column: 1 / -1;
}

.chart-cap {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: var(--ti-space-2);
  margin-bottom: var(--ti-space-3);
}

.chart-title {
  font-size: var(--ti-font-md);
  font-weight: 600;
  color: var(--ti-color-text);
}

.chart-meta {
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-secondary);
}

.trend-svg {
  display: block;
  width: 100%;
  height: auto;
}

.grid-line {
  stroke: var(--ti-color-border);
  stroke-width: 1;
}

.trend-area {
  fill: var(--ti-color-primary);
  fill-opacity: 0.1;
}

.trend-line {
  fill: none;
  stroke: var(--ti-color-primary);
  stroke-width: 2;
  stroke-linejoin: round;
  stroke-linecap: round;
}

.trend-dot {
  fill: var(--ti-color-bg-elevated);
  stroke: var(--ti-color-primary);
  stroke-width: 2;
}

.axis-text {
  fill: var(--ti-color-text-secondary);
  font-size: var(--ti-font-xs);
}

.split-bar {
  display: flex;
  height: 14px;
  overflow: hidden;
  background: var(--ti-color-bg-hover);
  border: 1px solid var(--ti-color-border-strong);
}

.split-seg--prompt { background: var(--ti-color-primary); }
.split-seg--completion { background: var(--ti-color-primary-light); }

.split-legend {
  list-style: none;
  margin: var(--ti-space-3) 0 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: var(--ti-space-2);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.split-legend li {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
}

.split-legend b {
  color: var(--ti-color-text);
  font-variant-numeric: tabular-nums;
}

.swatch {
  width: 10px;
  height: 10px;
  flex: 0 0 10px;
  display: inline-block;
}

.swatch--prompt { background: var(--ti-color-primary); }
.swatch--completion { background: var(--ti-color-primary-light); }

.scene-bars {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: var(--ti-space-2);
}

.scene-row {
  display: grid;
  grid-template-columns: 92px minmax(0, 1fr) 72px;
  align-items: center;
  gap: var(--ti-space-2);
}

.scene-name {
  justify-self: start;
}

.scene-track {
  display: block;
  height: 10px;
  background: var(--ti-color-bg-hover);
  border: 1px solid var(--ti-color-border);
}

.scene-fill {
  display: block;
  height: 100%;
  background: var(--ti-color-primary);
}

.scene-value {
  text-align: right;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text);
  font-variant-numeric: tabular-nums;
}

.chart-empty {
  margin: 0;
  padding: var(--ti-space-5) var(--ti-space-2);
  text-align: center;
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

@media (max-width: 900px) {
  .charts {
    grid-template-columns: 1fr;
  }
}

@media (prefers-reduced-motion: reduce) {
  .drawer-mask,
  .drawer-panel {
    transition: none;
  }
}
</style>
