import axios, { type AxiosError, type InternalAxiosRequestConfig } from 'axios'
import { ElMessage, ElMessageBox } from 'element-plus'
import router from '@/router'
import { useUserStore } from '@/stores/user'

/**
 * 统一 HTTP 出口（tasks 1.5.3，依据 plan 6.1 响应体约定、6.4 错误提示）。
 *
 * <p><b>为什么页面不许直接 axios：</b>错误分流（4xxxx 提示 / 5xxxx 弹窗带 traceId /
 * 401 跳登录）必须只有一处实现。分散到各页面，必然出现「这个页面弹窗、那个页面静默失败」，
 * 而静默失败是本项目明令禁止的——判断为空的页面会被当成「没有数据」，
 * 用户据此做出错误的课程建设决策。
 *
 * <p><b>三条约定：</b>
 * <ol>
 *   <li><b>成功只给 data。</b>调用方拿到的是 {@code data} 本身，不是整个信封；
 *       否则每个页面都要写 `res.data.data`，迟早有人漏一层。</li>
 *   <li><b>失败一定 reject。</b>提示与拒绝是两件事：提示给用户看，reject 让调用链停下。
 *       只提示不 reject 等于吞掉错误，页面会继续按「成功」往下走。</li>
 *   <li><b>traceId 一次请求一个。</b>前端也生成并带上，这样即使请求没到服务端
 *       （网关拒了、网络断了），报障时也能凭它去日志里对齐。</li>
 * </ol>
 */

/** 业务码：与后端 ErrorCode 一一对应，不在此处扩码（plan 6.1）。 */
export const CODE = {
  SUCCESS: 0,
  PARAM_INVALID: 40001,
  NO_PERMISSION: 40301,
  NOT_FOUND: 40401,
  STATE_CONFLICT: 40901,
  SYSTEM_ERROR: 50000,
} as const

/** 后端统一响应信封（plan 6.1）。 */
export interface ApiResponse<T> {
  code: number
  message: string
  data: T
  traceId: string
}

/**
 * 四字段分页出参（后端 `com.njuit.ti.common.web.PageResult`，plan 6.1）。
 *
 * <p>`total` 必须是 **`string`**：后端是 `long`，按 plan 6.1 的全局 `Long → String`
 * 序列化下发；生成的 `CoursePageVO.total` / `UserPageVO.total` 也是 string。
 * 手写 `number` 既与生成类型冲突，又会在计数超出 JS 安全整数时静默丢精度。
 *
 * <p><b>不是所有集合出参都是这个形状</b>：见 {@link SimplePage} 与 {@link ListEnvelope}。
 */
export interface PageResult<T> {
  list: T[]
  total: string
  page: number
  size: number
}

/** 两字段分页出参：`CoursePageVO` / `UserPageVO` 只有 `{ list, total }`，没有 page/size。 */
export interface SimplePage<T> {
  list: T[]
  total: string
}

/**
 * 纯列表出参：不少端点直接返回 `T[]`（`RoleVO[]`、`ParamVO[]`、`OpLogVO[]`、
 * `MetricCatalogVO[]`、`SuggestionVO[]` …），没有任何分页字段。
 * 它**不是**「total=0 的空分页」——折成 {@link PageResult} 等于凭空造出 page/size，
 * 把「没有分页」伪装成「第 1 页 0 条」。
 */
export type ListEnvelope<T> = T[]

/** 分页入参（`page` 从 1 起；不传由服务端取默认值，前端不预填）。 */
export interface PageParams {
  page?: number
  size?: number
}

/**
 * 后端未提供该能力时的显式拒绝：不发请求、不返回空数组、不返回 `undefined`，
 * 更不把 N 次逐条调用用 `Promise.all` 伪装成一次批量调用。
 *
 * <p>调用方仍然得到 reject（由本函数抛出），错误不会被 api/view 的 try/catch 吞掉；
 * 这类「根本没有端点」的失败不走 `request.ts` 的 HTTP 错误分流。
 */
export function unavailable(reason: string): never {
  throw new Error(reason)
}

/** traceId 的可接受形态与后端 TraceContext 一致：8~64 位字母数字与 -_。 */
function newTraceId(): string {
  const hex = '0123456789abcdef'
  let out = ''
  for (let i = 0; i < 32; i += 1) {
    out += hex[Math.floor(Math.random() * 16)]
  }
  return out
}

const service = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api/v1',
  timeout: 30_000,
})

service.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  const user = useUserStore()
  if (user.token) {
    config.headers.set('Authorization', `Bearer ${user.token}`)
  }

  // 每次请求一个 traceId，回写到响应体/响应头的是同一个（后端沿用入站值）
  config.headers.set('X-Trace-Id', newTraceId())

  // 写操作带幂等键（plan 6.1「所有写接口接受 Idempotency-Key」）：
  // 用户重复点击「提交」时，服务端据此识别为同一笔，而不是产生两条记录。
  const method = (config.method || 'get').toUpperCase()
  if (method !== 'GET' && method !== 'HEAD') {
    config.headers.set('Idempotency-Key', newTraceId())
  }

  return config
})

service.interceptors.response.use(
  (response) => {
    const body = response.data as ApiResponse<unknown> | undefined

    // 非信封响应（下载文件、Nginx 兜底页）原样返回，不套用业务码判断
    if (!body || typeof body.code !== 'number') {
      return response.data
    }

    if (body.code === CODE.SUCCESS) {
      return body.data
    }

    notifyBusinessError(body)
    return Promise.reject(new BusinessError(body))
  },
  (error: AxiosError<ApiResponse<unknown>>) => {
    const status = error.response?.status

    if (status === 401) {
      // 令牌过期/缺失：清态并跳登录。不弹窗——用户此刻要做的是重新登录，
      // 弹一个「请重新登录」的确认框只是多一步点击。
      useUserStore().clear()
      void router.push({ path: '/login', query: { redirect: router.currentRoute.value.fullPath } })
      return Promise.reject(error)
    }

    const body = error.response?.data
    if (body && typeof body.code === 'number') {
      notifyBusinessError(body)
      return Promise.reject(new BusinessError(body))
    }

    // 网关 502/503/504、网络中断、超时：没有业务码可依，一律按系统故障处理
    ElMessageBox.alert(
      `服务暂时不可用，请稍后重试。如持续出现，请把以下编号提供给管理员：${
        error.config?.headers?.get?.('X-Trace-Id') ?? '无'
      }`,
      '系统故障',
      { confirmButtonText: '知道了', type: 'error' },
    )
    return Promise.reject(error)
  },
)

/** 带业务码的失败。带上 body 便于调用方按需判断，而不必解析 message 文本。 */
export class BusinessError extends Error {
  constructor(readonly body: ApiResponse<unknown>) {
    super(body.message)
    this.name = 'BusinessError'
  }

  get code(): number {
    return this.body.code
  }
}

/**
 * 按码分流提示（plan 6.4 第 3 条）。
 *
 * <p>4xxxx 用 Toast：业务错误是「这次操作不成立」，用户改一下参数即可，
 * 不该被弹窗打断；5xxxx 用弹窗：系统故障用户无能为力，必须挡住并要求报障，
 * 且必须带上 traceId——没有它，排障只能靠时间点去猜。
 */
/** 同一文案的 Toast 合并窗口（毫秒）。 */
const TOAST_MERGE_WINDOW_MS = 1500

/** 上一次业务错提示：同文案在窗口内只弹一次。 */
let lastToast = { text: '', at: 0 }

/**
 * 4xxxx 统一走 Toast，但**同文案要合并**。
 *
 * <p>一次页面加载会并发多个请求（看板 5 个 `useAsync`：`batch` / `trends` / `drill` /
 * `summary` / `filterOptions`）。同一角色越权时它们会同时拿到同一个 40301，
 * 逐个弹就是 5 条一模一样的红字——用户会以为系统出了 5 个问题，实际是同一件。
 * 窗口内的重复文案直接丢弃；页面内的错误横幅仍照常显示，信息不丢。
 */
function toastOnce(text: string): void {
  const now = Date.now()
  if (lastToast.text === text && now - lastToast.at < TOAST_MERGE_WINDOW_MS) {
    return
  }
  lastToast = { text, at: now }
  ElMessage.error(text)
}

function notifyBusinessError(body: ApiResponse<unknown>): void {
  const message = body.message || '请求失败'

  if (body.code === CODE.NO_PERMISSION) {
    toastOnce(`无权限：${message}`)
    return
  }

  if (body.code >= CODE.SYSTEM_ERROR) {
    ElMessageBox.alert(`${message}（traceId：${body.traceId || '无'}）`, '系统故障', {
      confirmButtonText: '知道了',
      type: 'error',
    })
    return
  }

  toastOnce(message)
}

/**
 * 调用方在 `api/*.ts` 里写 `service.get<unknown, VO>(url, config)`：
 * 第二个泛型把 axios 默认的 `Promise<AxiosResponse<T>>` 覆盖成 `Promise<VO>`，
 * 因为成功拦截器已经把信封剥成 `body.data`，实际值就是 VO 本身。
 * 失败仍由拦截器 reject，调用方不需要（也不允许）在 api/view 里 try/catch 兜底。
 */
export default service
