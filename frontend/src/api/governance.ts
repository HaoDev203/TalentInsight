import type {
  CleaningExecuteRequest,
  CleaningExecuteResponse,
  CourseTagCreateRequest,
  CourseTagVO,
  DqHandleRequest,
  DqIssueVO,
  NormalizeRequest,
  NormalizeResponse,
  PendingTitleVO,
  StandardPositionVO,
  TagMappingRequest,
  TagSuggestionBatchVO,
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
 * <p><b>批量「建议」不是批量「确认」</b>：`suggestTagMappings` 是后端一个真实端点
 * （`POST /governance/tags/suggest`），它只写 `map_suggested_*`、不写 `mapped_to_id`；
 * 真正的打标动作仍由人工逐条 `confirmTagMapping` 完成（BI-10 / AC-55）。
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

/**
 * 可选的标到岗位全集：`GET /governance/std-positions`（tasks 4.3.7）。
 *
 * <p><b>这是待归一页的下拉数据源，不是可有可无的补充。</b>建议为空时页面必须仍能选一个岗位
 * （D-11 的人工校正路径），而确认入参就是这里每一项的 `id`。没有它，无建议的条目在界面上
 * 连一个可点的地方都没有——页面看着正常，实际一条也确认不了。
 *
 * <p>只返回启用项：停用岗不参与排行（附录 B.2），列进下拉等于提供一个必然错的选择。
 */
export function listStandardPositions(signal?: AbortSignal): Promise<StandardPositionVO[]> {
  return service.get<unknown, StandardPositionVO[]>('/governance/std-positions', { signal })
}

/** 未映射外部标签：`GET /governance/tags/unmapped`（带频次与已落库建议）。 */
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

/**
 * 启用中的课程技能标签全集：`GET /governance/tags/course-tags`（tasks 4.3.10）。
 *
 * <p>这是「外部先新建几个标签」之后，AI 唯一允许选用的目标集合，也是映射页下拉的数据源。
 * 只返回启用项：停用标签不再参与候选，历史映射仍可查。
 */
export function listCourseTags(signal?: AbortSignal): Promise<CourseTagVO[]> {
  return service.get<unknown, CourseTagVO[]>('/governance/tags/course-tags', { signal })
}

/** 新建课程技能标签：`POST /governance/tags/course-tags`；同名 40901、维度非法 40001、非专业负责人 40301。 */
export function createCourseTag(request: CourseTagCreateRequest): Promise<CourseTagVO> {
  return service.post<unknown, CourseTagVO>('/governance/tags/course-tags', request)
}

/** 停用课程技能标签：`POST /governance/tags/course-tags/{id}/disable`（软删，历史映射保留）。 */
export function disableCourseTag(id: string): Promise<void> {
  return service.post<unknown, void>(
    `/governance/tags/course-tags/${encodeURIComponent(id)}/disable`,
  )
}

/**
 * 人工发起 T-02 批量映射建议：`POST /governance/tags/suggest`（tasks 4.3.10）。
 *
 * <p><b>只写建议列，不写映射列</b>：返回的 `reason` 在模型不可用时必须显式展示，
 * 不能把「没算出建议」渲染成「无匹配」；每条建议仍需人工逐条确认才生效（BI-10）。
 */
export function suggestTagMappings(
  limit?: number,
  signal?: AbortSignal,
): Promise<TagSuggestionBatchVO> {
  return service.post<unknown, TagSuggestionBatchVO>(
    '/governance/tags/suggest',
    undefined,
    { params: limit === undefined ? undefined : { limit }, signal },
  )
}

/** 后端未提供质量评分端点（P-27：plan 6.2 整条缺 `/governance/score`）。 */
export const SCORE_UNAVAILABLE = '后端未提供质量评分端点（P-27）'

/** 质量评分：显式不可用，不返回 0 / 空对象冒充「算过了」。 */
export function getQualityScore(): never {
  return unavailable(SCORE_UNAVAILABLE)
}

