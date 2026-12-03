import type {
  CooccurrenceVO,
  ExtractRetryRequest,
  ExtractRetryVO,
  UnmappedTagVO,
} from '@/types/api.generated'
import service, { type PageParams, type PageResult } from './request'
import { listUnmappedTags } from './governance'

/**
 * 技能分析客户端：`SkillController` 的两个真实端点。
 *
 * <p><b>共现只有「单个技能 → Top N」，没有 N×N 矩阵</b>（D-31 已把矩阵移出本期）：
 * 出参是平铺的 `items`，这里也不构造任何按行列堆叠的结构。
 *
 * <p><b>没有 `GET /analysis/tags/unmapped`（P-62）</b>：同一份「未映射外部标签 + 引用频次」
 * 数据由 `ti-governance` 的 `TagController` 提供，建第二个端点会让频次口径分叉。
 * 故 `getShortageTags` 直接复用 `governance.listUnmappedTags`，不另发一次 axios、
 * 也不拼一个不存在的 `/analysis/tags/unmapped`。
 */

export interface CooccurrenceParams {
  region?: string
  positionId?: string
  from?: string
  to?: string
  topN?: number
}

/** 单技能共现 Top N：`GET /analysis/skills/{tagId}/cooccurrence`；tagId 不存在由服务端 40401。 */
export function getCooccurrence(
  tagId: string,
  params: CooccurrenceParams = {},
  signal?: AbortSignal,
): Promise<CooccurrenceVO> {
  return service.get<unknown, CooccurrenceVO>(
    `/analysis/skills/${encodeURIComponent(tagId)}/cooccurrence`,
    { params, signal },
  )
}

/** 触发补抽：`POST /analysis/extract/retry`，返回受理统计而非抽取结果。 */
export function retryExtract(request?: ExtractRetryRequest): Promise<ExtractRetryVO> {
  return service.post<unknown, ExtractRetryVO>('/analysis/extract/retry', request)
}

/** 紧缺标签入口数据：复用治理域真实的未映射标签分页端点（不直接 axios）。 */
export function getShortageTags(
  params: PageParams = {},
  signal?: AbortSignal,
): Promise<PageResult<UnmappedTagVO>> {
  // 本函数不直接发 axios，但取消链必须继续往下传，否则 useAsync 的 abort 到不了 HTTP 请求
  return listUnmappedTags(params, signal)
}
