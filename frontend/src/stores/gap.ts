import { ref, shallowRef } from 'vue'
import { defineStore } from 'pinia'
import type { CurriculumGapVO } from '@/types/api.generated'
import {
  getGapTask,
  getGapTaskResult,
  submitGapTask,
  type GapParams,
  type GapTaskVO,
} from '@/api/gap'
import { BusinessError, CODE } from '@/api/request'

/**
 * 课程缺口分析态（tasks 6.9.8；plan 5.3.1、D-38；AC-33/34/35、AC-65/66）。
 *
 * <p><b>为什么是「提交 + 轮询」而不是一次请求。</b>网关的上游超时是 10 秒，
 * 模型经常更久。一次请求要么 504，要么页面长时间无反馈。现在的节奏是：
 * 提交拿 `taskId` → 每 2 秒查状态 → 终态取结果。
 *
 * <p><b>任务号进 URL，由页面负责同步</b>：store 只管「当前在跟哪个任务」，
 * 刷新后页面从 `?task=` 读回来调 {@link resume}，不必重新提交——
 * 否则用户一刷新就白等一次，还会白烧一次模型调用。
 *
 * <p><b>三态是业务结论，不是执行结果</b>（AC-33/34/35、BI-09/BI-12）：
 * 「正常 / 依据不足 / 分析不可用」都是任务**成功**返回的结论；
 * 任务 `FAILED` 才是系统/模型执行失败。两者混用会让「数据不够」被渲染成故障弹窗，
 * 或让「模型挂了」被读成「本校不缺课」。
 *
 * <p><b>请求被取消时状态不落地</b>：筛选条件连发多次时，慢的旧请求后到会覆盖新结论；
 * 这里每次请求带同一个 `AbortSignal`，被取消/被新请求取代时直接返回，不写任何结论字段。
 */

/** 三态结论（对应后端 `GapStatus.label()` 的中文值）。 */
export type GapConclusion = 'normal' | 'insufficient' | 'unavailable'

/**
 * 单次交互的 UI 态。
 *
 * <p>`expired` 是独立状态而不是 `error` 的一种：任务失效的处置是「重新发起」，
 * 其他错误的处置是「看看原因再重试」。混成一个态，页面只能给一个按钮，
 * 用户点了也不会好。
 */
export type GapViewState = 'idle' | 'submitting' | 'polling' | 'expired' | 'error'

/** 后端 `CurriculumGapVO.status` 的三种中文取值，逐字对齐 `GapStatus`。 */
export const GAP_STATUS_LABEL = {
  normal: '正常',
  insufficient: '依据不足',
  unavailable: '分析不可用',
} as const

/** 轮询间隔：2 秒。再快没有意义（模型不会瞬间返回），再慢等待感明显。 */
export const POLL_INTERVAL_MS = 2000

/** 任务终态（后端 `AiTaskStatus` 的枚举名）。 */
export const TERMINAL_TASK_STATUS = new Set(['SUCCESS', 'FAILED'])

/** 未知状态一律按「分析不可用」，绝不折成「正常」；`vo.reason` 原样保留给页面展示。 */
export function conclusionOf(vo: CurriculumGapVO): GapConclusion {
  if (vo.status === GAP_STATUS_LABEL.normal) {
    return 'normal'
  }
  if (vo.status === GAP_STATUS_LABEL.insufficient) {
    return 'insufficient'
  }
  return 'unavailable'
}

/** 筛选条件的稳定键：字段顺序固定，未选的项由 JSON.stringify 省略。 */
function keyOf(params: GapParams): string {
  return JSON.stringify({
    region: params.region,
    from: params.from,
    to: params.to,
    topN: params.topN,
  })
}

export const useGapStore = defineStore('gap', () => {
  const viewState = ref<GapViewState>('idle')
  const error = ref<string | null>(null)
  const conclusion = ref<GapConclusion | null>(null)
  const result = shallowRef<CurriculumGapVO | null>(null)
  /** 筛选条件 → 结论；仅内存，不落盘。 */
  const conclusions = shallowRef<Record<string, CurriculumGapVO>>({})
  const lastParams = ref<GapParams | null>(null)

  /** 当前在跟的任务；页面据此把 `?task=` 写进 URL。 */
  const taskId = ref<string | null>(null)
  /** 任务执行态快照（status/total/progress/reason）。 */
  const task = shallowRef<GapTaskVO | null>(null)
  /** 已用秒数：由本地时钟算，不依赖后端，刷新后从 0 重新计。 */
  const elapsedSeconds = ref(0)

  let timer: ReturnType<typeof setTimeout> | null = null
  let active: AbortController | null = null
  let startedAt = 0

  function stopTimer(): void {
    if (timer !== null) {
      clearTimeout(timer)
      timer = null
    }
  }

  function abortInFlight(): void {
    active?.abort()
    active = null
  }

  /** 停掉当前任务跟踪（不发请求、不改结论）。 */
  function stop(): void {
    stopTimer()
    abortInFlight()
  }

  function scheduleNext(controller: AbortController): void {
    stopTimer()
    timer = setTimeout(() => {
      void pollOnce(controller)
    }, POLL_INTERVAL_MS)
  }

  /**
   * 提交一次分析。
   *
   * <p>错误提示由 `request.ts` 统一分流；本 store 只把失败落成 `error` 态供页面展示，
   * **不返回空结论、不把失败当成功**（静默失败会让页面把错误页读成空数据页）。
   */
  async function analyze(params: GapParams = {}): Promise<void> {
    stop()
    // 新一次分析：旧结论先清掉，避免「新筛选还没算完，页面显示的是上一轮的数」
    conclusion.value = null
    result.value = null
    error.value = null
    task.value = null
    taskId.value = null
    elapsedSeconds.value = 0
    viewState.value = 'submitting'

    const controller = new AbortController()
    active = controller
    try {
      const submitted = await submitGapTask(params, controller.signal)
      if (controller.signal.aborted || active !== controller) {
        return
      }
      taskId.value = submitted.taskId
      task.value = submitted
      lastParams.value = { ...params }
      startedAt = Date.now()
      viewState.value = 'polling'
      scheduleNext(controller)
    } catch (err) {
      if (controller.signal.aborted || active !== controller) {
        return
      }
      error.value = messageOf(err)
      viewState.value = 'error'
    }
  }

  /**
   * 续跟一个已存在的任务（刷新页面、从别的页面返回、点开分享链接）。
   *
   * <p>**不重新提交**：任务可能已经跑了一半，重提等于让用户再等一遍、再烧一次 token。
   */
  function resume(id: string): void {
    stop()
    error.value = null
    taskId.value = id
    task.value = null
    conclusion.value = null
    result.value = null
    startedAt = Date.now()
    elapsedSeconds.value = 0
    viewState.value = 'polling'
    const controller = new AbortController()
    active = controller
    void pollOnce(controller)
  }

  async function pollOnce(controller: AbortController): Promise<void> {
    const id = taskId.value
    if (!id || controller.signal.aborted || active !== controller) {
      return
    }
    elapsedSeconds.value = Math.round((Date.now() - startedAt) / 1000)
    try {
      const current = await getGapTask(id, controller.signal)
      if (controller.signal.aborted || active !== controller) {
        return
      }
      task.value = current
      if (current.status === 'FAILED') {
        stopTimer()
        error.value = current.reason || '任务执行失败（服务端未给出原因）'
        viewState.value = 'error'
        return
      }
      if (current.status !== 'SUCCESS') {
        scheduleNext(controller)
        return
      }
      await loadResult(id, controller)
    } catch (err) {
      if (controller.signal.aborted || active !== controller) {
        return
      }
      stopTimer()
      // 404 = 任务已被回收或服务重启（AC-66）：给出「重新发起」而不是「重试同一个任务」
      viewState.value = isTaskGone(err) ? 'expired' : 'error'
      error.value = messageOf(err)
    }
  }

  async function loadResult(id: string, controller: AbortController): Promise<void> {
    try {
      const vo = await getGapTaskResult(id, controller.signal)
      if (controller.signal.aborted || active !== controller) {
        return
      }
      const params = lastParams.value ?? {}
      conclusions.value = { ...conclusions.value, [keyOf(params)]: vo }
      result.value = vo
      conclusion.value = conclusionOf(vo)
      viewState.value = 'idle'
      stopTimer()
    } catch (err) {
      if (controller.signal.aborted || active !== controller) {
        return
      }
      stopTimer()
      viewState.value = isTaskGone(err) ? 'expired' : 'error'
      error.value = messageOf(err)
    }
  }

  /**
   * 取消跟踪：不算错误，也不写结论；只把 UI 从等待态收回 idle。
   *
   * <p>服务端任务仍在跑（进程内任务没有取消语义）：这符合「模型调用的钱已经花了，
   * 不如让它跑完」。用户再发起时是另一个任务，不会互相覆盖。
   */
  function cancel(): void {
    stop()
    task.value = null
    taskId.value = null
    viewState.value = 'idle'
  }

  return {
    viewState,
    error,
    conclusion,
    result,
    conclusions,
    lastParams,
    taskId,
    task,
    elapsedSeconds,
    analyze,
    resume,
    cancel,
    stop,
  }
})

function isTaskGone(err: unknown): boolean {
  return err instanceof BusinessError && err.code === CODE.NOT_FOUND
}

function messageOf(err: unknown): string {
  if (err instanceof Error) {
    return err.message
  }
  return '缺口分析失败'
}
