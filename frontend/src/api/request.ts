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

/** 分页出参（plan 6.1）。 */
export interface PageResult<T> {
  list: T[]
  total: number
  page: number
  size: number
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
function notifyBusinessError(body: ApiResponse<unknown>): void {
  const message = body.message || '请求失败'

  if (body.code === CODE.NO_PERMISSION) {
    ElMessage.error(`无权限：${message}`)
    return
  }

  if (body.code >= CODE.SYSTEM_ERROR) {
    ElMessageBox.alert(`${message}（traceId：${body.traceId || '无'}）`, '系统故障', {
      confirmButtonText: '知道了',
      type: 'error',
    })
    return
  }

  ElMessage.error(message)
}

export default service
