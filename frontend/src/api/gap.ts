import type { CurriculumGapVO } from '@/types/api.generated'
import service from './request'

/**
 * 课程缺口分析客户端：**异步任务三端点**（plan 6.2、5.3.1、D-38）。
 *
 * <p><b>为什么不再用 `GET /analysis/curriculum-gap`。</b>网关的上游超时是 **10 秒**，
 * 而一次模型调用经常更久。同步端点在真实模型下只会得到 504，页面除了「失败」什么都看不到，
 * 或者更糟——一直转圈。所以改成：提交拿任务号 → 轮询状态 → 终态取结果。
 *
 * <p><b>前端路由 `/resource/curriculum-gap` 与后端前缀 `/analysis/...` 刻意不同</b>
 * （plan 6.3 第 6 条）：路由回答「用户在侧栏哪一栏找到这一页」，接口回答
 * 「数据由哪个服务提供」。不要因为前缀不同就把 URL 拼成 `/resource/curriculum-gap`。
 *
 * <p>本文件只发请求、透传 `AbortSignal`，**不读写 localStorage / sessionStorage**；
 * 任务号由 store 持有并同步到 URL（刷新可续看），不落持久层。
 */

export interface GapParams {
  region?: string
  from?: string
  to?: string
  topN?: number
}

/** 后端 `kind` 白名单本期只有这一个（D-40：T-06 先打通）。 */
export const GAP_TASK_KIND = 'CURRICULUM_GAP'

/**
 * 任务状态（对应后端 `AiTaskVO`）。
 *
 * <p>`status` 是**执行态**（QUEUED / RUNNING / SUCCESS / FAILED），不是业务结论；
 * 业务三态（正常 / 依据不足 / 分析不可用）在 `getGapTaskResult` 的 `CurriculumGapVO.status` 里。
 * 两者不可互换：把「分析不可用」当任务失败渲染成故障，用户会去报障而不是去补数据。
 */
export interface GapTaskVO {
  taskId: string
  status: string
  total: number
  success: number
  failed: number
  progress: number
  reason: string | null
}

/** 提交分析任务；立刻返回任务号，服务端不等模型。 */
export function submitGapTask(
  params: GapParams = {},
  signal?: AbortSignal,
): Promise<GapTaskVO> {
  return service.post<unknown, GapTaskVO>(
    '/analysis/ai-tasks',
    { kind: GAP_TASK_KIND, ...params },
    { signal },
  )
}

/** 查任务状态与进度。任务失效（服务重启/超时回收）时后端返回 40401。 */
export function getGapTask(taskId: string, signal?: AbortSignal): Promise<GapTaskVO> {
  return service.get<unknown, GapTaskVO>(
    `/analysis/ai-tasks/${encodeURIComponent(taskId)}`,
    { signal },
  )
}

/**
 * 取结果，**只在终态成功时**可读。
 *
 * <p>后端未完成时返回 40901 而不是空结果：空结果会被页面读成「没有缺口」，
 * 而真相是「还没算完」（AC-34 要防的正是这类误读）。
 */
export function getGapTaskResult(
  taskId: string,
  signal?: AbortSignal,
): Promise<CurriculumGapVO> {
  return service.get<unknown, CurriculumGapVO>(
    `/analysis/ai-tasks/${encodeURIComponent(taskId)}/result`,
    { signal },
  )
}
