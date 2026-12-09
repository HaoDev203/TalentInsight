import { ref, shallowRef } from 'vue'

/**
 * 取数编排：加载 / 空 / 错误 / 不可计算四态 + 请求取消（tasks 6.2.6、plan 6.3「四条统一策略」1~2）。
 *
 * <p><b>为什么必须在这里统一取消。</b>筛选条件变化会连发多次请求，而它们不保证按序返回。
 * 不取消的话，慢的旧请求后到、把新结果覆盖掉——用户看到的是上一次筛选的数据，
 * 却以为是这次的结论。这类错误不会报错、不会崩，只是数字悄悄错了，最难发现。
 * `api/*.ts` 的 GET 函数已把 `signal` 透传给 axios，这里的 abort 会真正取消 HTTP 请求，
 * 而不是只在前端忽略旧结果。
 *
 * <p><b>「空」与「不可计算」是两回事。</b>空态表示没有符合条件的数据；
 * 不可计算表示数据存在但口径不成立（例如分母为 0）。后者必须显示原因文案，
 * 显示 0 会被读成「数量为零」，进而得出相反的业务结论（AC-17）。
 */
export interface AsyncState<T> {
  data: T | null
  loading: boolean
  error: string | null
  /** 不可计算时后端给出的原因；非空时页面显示原因而非 0 */
  reason: string | null
}

/**
 * @typeParam P 本次取数的筛选参数类型；不传时 `run()` 无参。
 */
export function useAsync<T, P = void>(loader: (signal: AbortSignal, params?: P) => Promise<T>) {
  const state = shallowRef<AsyncState<T>>({
    data: null,
    loading: false,
    error: null,
    reason: null,
  })
  const controller = ref<AbortController | null>(null)

  async function run(params?: P): Promise<void> {
    controller.value?.abort()
    const current = new AbortController()
    controller.value = current

    state.value = { data: state.value.data, loading: true, error: null, reason: null }

    try {
      const data = await loader(current.signal, params)
      // 双判：signal.aborted 覆盖「被新 run / cancel 取消」；controller 身份覆盖
      // 旧请求在 controller 已被替换后才 resolve 的时序。任一命中都不落地旧结果。
      if (current.signal.aborted || controller.value !== current) {
        return
      }
      state.value = { data, loading: false, error: null, reason: null }
    } catch (err) {
      if (current.signal.aborted || controller.value !== current) {
        // 主动取消不是错误，不回填 error，否则页面会闪一下「加载失败」
        return
      }
      state.value = {
        data: null,
        loading: false,
        error: err instanceof Error ? err.message : '加载失败',
        reason: null,
      }
    }
  }

  function cancel(): void {
    controller.value?.abort()
    // 取消只停 loading：不写 error、不写 reason、不落地被取消请求的旧结果
    state.value = { ...state.value, loading: false }
  }

  /**
   * 页面从 VO 的 status / reason 判定「不可计算」后登记原因。
   * 置原因即清空数值，避免同一帧里既显示原因又留着上一次的旧数。
   */
  function setReason(reason: string | null): void {
    state.value = { data: null, loading: false, error: null, reason }
  }

  /**
   * 回到初始态并取消在途请求（v4.96，tasks 6.9.14）。
   *
   * <p>用于「当前选中的对象被删掉了」：只换选中 id 是不够的，`state.data` 里还留着
   * 上一个对象的列表，页面会把已删对象的明细继续显示出来——看起来像没删干净。
   * 这里只清状态，不发请求；要不要重新取数由调用方决定。
   */
  function reset(): void {
    controller.value?.abort()
    state.value = { data: null, loading: false, error: null, reason: null }
  }

  /** 不可计算：有原因码。与 `isEmpty()` 互斥，页面据此选原因文案还是空态文案。 */
  function isUncomputable(): boolean {
    return state.value.reason !== null && state.value.reason !== ''
  }

  /** 空态判定：无错误、无不可计算原因、未加载中、数据为空 */
  function isEmpty(): boolean {
    const d = state.value.data
    if (state.value.loading || state.value.error || isUncomputable() || d === null) {
      return false
    }
    if (Array.isArray(d)) {
      return d.length === 0
    }
    return false
  }

  return { state, run, cancel, isEmpty, isUncomputable, setReason, reset }
}
