import { ref, shallowRef } from 'vue'

/**
 * 取数编排：加载 / 空 / 错误三态 + 请求取消（tasks 1.5.2、plan 6.3「四条统一策略」1~2）。
 *
 * <p><b>为什么必须在这里统一取消。</b>筛选条件变化会连发多次请求，而它们不保证按序返回。
 * 不取消的话，慢的旧请求后到、把新结果覆盖掉——用户看到的是上一次筛选的数据，
 * 却以为是这次的结论。这类错误不会报错、不会崩，只是数字悄悄错了，最难发现。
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

export function useAsync<T>(loader: (signal: AbortSignal) => Promise<T>) {
  const state = shallowRef<AsyncState<T>>({
    data: null,
    loading: false,
    error: null,
    reason: null,
  })
  const controller = ref<AbortController | null>(null)

  async function run(): Promise<void> {
    controller.value?.abort()
    const current = new AbortController()
    controller.value = current

    state.value = { data: state.value.data, loading: true, error: null, reason: null }

    try {
      const data = await loader(current.signal)
      if (current.signal.aborted) {
        return
      }
      state.value = { data, loading: false, error: null, reason: null }
    } catch (err) {
      if (current.signal.aborted) {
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
    state.value = { ...state.value, loading: false }
  }

  /** 空态判定：无错误、未加载中、数据为空 */
  function isEmpty(): boolean {
    const d = state.value.data
    if (state.value.loading || state.value.error || d === null) {
      return false
    }
    if (Array.isArray(d)) {
      return d.length === 0
    }
    return false
  }

  return { state, run, cancel, isEmpty }
}
