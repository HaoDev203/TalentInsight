import type {
  CleaningExecuteRequest,
  CleaningExecuteResponse,
  DqHandleRequest,
  DqIssueVO,
  NormalizeRequest,
  NormalizeResponse,
  PendingTitleVO,
  TagMappingRequest,
  TraceVO,
  UnmappedTagVO,
} from '@/types/api.generated'
import service, { type PageParams, type PageResult, unavailable } from './request'

/**
 * 数据治理客户端：`QualityController`、`NormalizeController`、`TagController`、
 * `CleaningRuleController` 的真实端点。
 *
 * <p><b>确认类端点全部是逐条的</b>（`POST /{id}/normalize`、`POST /{id}/map`）：
 * 后端没有批量确认端点，因此这里**不提供** `Promise.all` 包装出来的「批量」函数。
 * 逐条循环 N 次会被误读成「一次批量确认」，而它产生的其实是 N 个独立事务、
 * N 条独立留痕，失败时还留下一半已确认的数据。
 *
 * <p><b>质量评分无端点（P-27）</b>：plan 6.2 整条缺 `/governance/score`，
 * tasks 6.6.1 却列了 `score`；这里显式登记为不可用，不返回 0 或空对象冒充评分结果。
 */

export interface DqIssueQueryParams extends PageParams {
  status?: string
  issueType?: string
}

export interface PendingTitleParams extends PageParams {
  keyword?: string
}

/** 质量台账分页：`GET /governance/dq-issues`（四字段 PageResult）。 */
export function listDqIssues(
  params: DqIssueQueryParams = {},
  signal?: AbortSignal,
): Promise<PageResult<DqIssueVO>> {
  return service.get<unknown, PageResult<DqIssueVO>>('/governance/dq-issues', { params, signal })
}

/** 处理一条台账：`POST /governance/dq-issues/{id}/handle`。 */
export function handleDqIssue(id: string, request: DqHandleRequest): Promise<DqIssueVO> {
  return service.post<unknown, DqIssueVO>(
    `/governance/dq-issues/${encodeURIComponent(id)}/handle`,
    request,
  )
}

/** 执行一条清洗规则：`POST /governance/cleaning-rules/{id}/execute`，返回命中数与 diff。 */
export function executeCleaningRule(
  id: string,
  request: CleaningExecuteRequest,
): Promise<CleaningExecuteResponse> {
  return service.post<unknown, CleaningExecuteResponse>(
    `/governance/cleaning-rules/${encodeURIComponent(id)}/execute`,
    request,
  )
}

/** 逐条溯源：`GET /governance/posts/{id}/trace`（主键是发布帖 id，不是台账行 id）。 */
export function getPostTrace(postId: string, signal?: AbortSignal): Promise<TraceVO> {
  return service.get<unknown, TraceVO>(`/governance/posts/${encodeURIComponent(postId)}/trace`, {
    signal,
  })
}

/** 待归一队列：`GET /governance/job-titles/pending`（四字段 PageResult）。 */
export function listPendingTitles(
  params: PendingTitleParams = {},
  signal?: AbortSignal,
): Promise<PageResult<PendingTitleVO>> {
  return service.get<unknown, PageResult<PendingTitleVO>>('/governance/job-titles/pending', {
    params,
    signal,
  })
}

/** 确认归一（逐条）：`POST /governance/job-titles/{id}/normalize`；重复确认由服务端 40901。 */
export function confirmNormalize(
  id: string,
  request: NormalizeRequest,
): Promise<NormalizeResponse> {
  return service.post<unknown, NormalizeResponse>(
    `/governance/job-titles/${encodeURIComponent(id)}/normalize`,
    request,
  )
}

/** 未映射外部标签：`GET /governance/tags/unmapped`（四字段 PageResult）。 */
export function listUnmappedTags(
  params: PageParams = {},
  signal?: AbortSignal,
): Promise<PageResult<UnmappedTagVO>> {
  return service.get<unknown, PageResult<UnmappedTagVO>>('/governance/tags/unmapped', {
    params,
    signal,
  })
}

/** 确认标签映射（逐条）：`POST /governance/tags/{id}/map`；已确认不可覆盖，服务端 40901。 */
export function confirmTagMapping(id: string, request: TagMappingRequest): Promise<void> {
  return service.post<unknown, void>(`/governance/tags/${encodeURIComponent(id)}/map`, request)
}

/** 后端未提供质量评分端点（P-27：plan 6.2 整条缺 `/governance/score`）。 */
export const SCORE_UNAVAILABLE = '后端未提供质量评分端点（P-27）'

/** 质量评分：显式不可用，不返回 0 / 空对象冒充「算过了」。 */
export function getQualityScore(): never {
  return unavailable(SCORE_UNAVAILABLE)
}

/** 后端未提供批量确认端点：归一与标签映射都只有逐条 `POST /{id}/...`。 */
export const BATCH_CONFIRM_UNAVAILABLE =
  '后端未提供批量确认端点；请逐条调用 confirmNormalize / confirmTagMapping，不得用 Promise.all 伪装一次批量调用'

/** 批量归一确认：显式不可用。 */
export function confirmNormalizeBatch(): never {
  return unavailable(BATCH_CONFIRM_UNAVAILABLE)
}

/** 批量标签映射确认：显式不可用。 */
export function confirmTagMappingBatch(): never {
  return unavailable(BATCH_CONFIRM_UNAVAILABLE)
}
