import type {
  CoursePageVO,
  CourseRequest,
  CoverageVO,
  DownloadTicketVO,
  KnowledgePointRequest,
  KnowledgePointVO,
  ProjectCaseRequest,
  ProjectCaseVO,
  ReviewRequest,
  SuggestionRequest,
  SuggestionVO,
} from '@/types/api.generated'
import service, { type PageParams } from './request'
import type { AxiosProgressEvent } from 'axios'

/**
 * 课程与资源客户端：`CourseController`、`KnowledgePointController`、
 * `ProjectCaseController`、`CoverageController`、`CourseUpdateSuggestionController` 的真实端点。
 *
 * <p><b>新建类端点返回的是 `{ xxxId }`，不是新建好的对象</b>：后端是
 * `ApiResponse<Map<String, Long>>`，`Long` 按 plan 6.1 序列化为字符串，故下面的
 * `string` 不是随意选的。
 *
 * <p><b>`issueDownloadTicket` 返回 `DownloadTicketVO`，不是 blob</b>：下载走
 * 「先签短时令牌、再凭令牌取文件」两步，磁盘路径既不在列表里也不在这个响应里。
 * 前端不在此处拼文件直链。
 */

export interface ProjectCaseQuery {
  keyword?: string
  courseId?: string
}

export interface CoverageQuery {
  /** 不给 = 全部课程的全局覆盖率 */
  courseId?: string
}

export interface SuggestionQuery {
  courseId?: string
  status?: string
}

/** 课程列表：`GET /resource/courses`，出参是两字段 `{list,total}`（`CoursePageVO`）。 */
export function listCourses(params: PageParams = {}, signal?: AbortSignal): Promise<CoursePageVO> {
  return service.get<unknown, CoursePageVO>('/resource/courses', { params, signal })
}

/**
 * 新建课程：`POST /resource/courses` → `{ courseId }`。
 *
 * <p>入参用 `Omit<CourseRequest, 'code'>`：后端 `CourseRequest.code` 不采纳
 * （领域 `Course` 无该字段，P-64），传了也会被静默丢弃。让类型层就说实话，
 * 免得界面照着类型造一个「填了没用」的输入框——与 `updateCourseStatus` 用
 * `Pick` 表达「只能改状态」是同一手法。
 */
export function createCourse(
  request: Omit<CourseRequest, 'code'>,
): Promise<{ courseId: string }> {
  return service.post<unknown, { courseId: string }>('/resource/courses', request)
}

/**
 * 修改课程：`PUT /resource/courses/{id}`。本期**只能改状态**（`CourseController`
 * 的 `CourseRequest` 只读取 `status`），故入参用 `Pick<..., 'status'>`，
 * 不假装能改名称/学分/学时（登记于 P-64）。
 */
export function updateCourseStatus(
  id: string,
  request: Pick<CourseRequest, 'status'>,
): Promise<void> {
  return service.put<unknown, void>(`/resource/courses/${encodeURIComponent(id)}`, request)
}

/**
 * 删除课程：`DELETE /resource/courses/{id}`（v4.96 / tasks 6.9.14；AC-74）。
 *
 * <p><b>这是本页唯一的破坏性操作</b>：后端软删课程**并级联**它下面的全部知识技能点
 * （数据行保留、列表与覆盖率分母一起缩小）。调用方必须自己先做二次确认——
 * 这里不弹窗，`api/*.ts` 只负责发请求，把「要不要问用户」留给页面，
 * 否则同一个接口在两个页面里会给出两套确认话术。
 *
 * <p>失败语义：课程不存在或已删过 → `404/40401`；同名课程已被删过、名字仍占着 →
 * `409/40901`（重建时才会遇到）。两者都要让调用方看见，不能吞成「删除成功」。
 */
export function deleteCourse(id: string): Promise<void> {
  return service.delete<unknown, void>(`/resource/courses/${encodeURIComponent(id)}`)
}

/** 按课程列技能点：`GET /resource/knowledge-points?courseId=...`（courseId 必填）。 */
export function listKnowledgePoints(
  courseId: string,
  signal?: AbortSignal,
): Promise<KnowledgePointVO[]> {
  return service.get<unknown, KnowledgePointVO[]>('/resource/knowledge-points', {
    params: { courseId },
    signal,
  })
}

/** 新建技能点：`POST /resource/knowledge-points` → `{ kpId }`（多标签原样提交）。 */
export function createKnowledgePoint(
  request: KnowledgePointRequest,
): Promise<{ kpId: string }> {
  return service.post<unknown, { kpId: string }>('/resource/knowledge-points', request)
}

/**
 * 改技能点的名称与标签关联：`PUT /resource/knowledge-points/{id}`（v4.95 / tasks 4.5.7）。
 *
 * <p><b>`tagIds` 是目标集合，不是增量</b>：传「这个点最后该有哪些标签」，后端把不在集合里的
 * 关联软删、把集合里缺的补上。前端不要自己算差集——页面状态与库状态一旦各算一遍，
 * 两次保存之后就会分叉，而且不会报错。
 *
 * <p>编码按原值回传即可：后端不从 body 里读课程，也不会改编码的唯一键。
 */
export function updateKnowledgePoint(
  id: string,
  request: Omit<KnowledgePointRequest, 'courseId'>,
): Promise<{ kpId: string }> {
  return service.put<unknown, { kpId: string }>(
    `/resource/knowledge-points/${encodeURIComponent(id)}`,
    request,
  )
}

/** 检索项目案例：`GET /resource/project-cases`（可跨课程），返回纯数组。 */
export function searchProjectCases(
  params: ProjectCaseQuery = {},
  signal?: AbortSignal,
): Promise<ProjectCaseVO[]> {
  return service.get<unknown, ProjectCaseVO[]>('/resource/project-cases', { params, signal })
}

/** 新建案例：`POST /resource/project-cases` → `{ caseId }`。 */
export function createProjectCase(request: ProjectCaseRequest): Promise<{ caseId: string }> {
  return service.post<unknown, { caseId: string }>('/resource/project-cases', request)
}

/**
 * 上传新案例：`POST /resource/project-cases/upload`（multipart）→ `{ caseId }`。
 *
 * <p>与 {@link createProjectCase} 的分工：那个只登记「文件已在存储里」的元信息，
 * 这个**自己带文件**。界面上传走这条——调用方不需要知道存储结构，也拿不到磁盘路径
 * （路径由服务端 `FileStorage.store` 生成并直接落库）。
 *
 * <p>用 `FormData` 而不是 JSON：字节无法安全地塞进 JSON（base64 会把 20MB 撑成 27MB，
 * 还要额外处理编码），multipart 是浏览器原生能力。
 */
export function uploadProjectCase(
  form: FormData,
  onUploadProgress?: (event: AxiosProgressEvent) => void,
): Promise<{ caseId: string }> {
  return service.post<unknown, { caseId: string }>('/resource/project-cases/upload', form, {
    onUploadProgress,
  })
}

/** 下载令牌：`GET /resource/project-cases/{id}/download` → `DownloadTicketVO`（非 blob）。 */
export function issueDownloadTicket(id: string, signal?: AbortSignal): Promise<DownloadTicketVO> {
  return service.get<unknown, DownloadTicketVO>(
    `/resource/project-cases/${encodeURIComponent(id)}/download`,
    { signal },
  )
}

/**
 * 凭短时令牌取文件字节：`GET {location}` → Blob。
 *
 * <p><b>为什么用 axios 而不是 `<a href>`</b>：网关的 `PublicPaths` 白名单只有登录与健康检查，
 * `/api/v1/files/**` 不在其中，浏览器直接打开链接不会带 `Authorization`，会被网关 401。
 * 走请求实例则自动带上 JWT，再到服务端校验短时令牌——两道都过才出字节，安全模型不变。
 *
 * <p>`baseURL` 置空是必须的：`location` 已经是 `/api/v1/files/{token}` 的完整路径，
 * 再用默认 baseURL（`/api/v1`）会拼成 `/api/v1/api/v1/files/...`。
 * 响应拦截器对「非信封响应」原样返回，Blob 不会被当成业务报文解析。
 */
export function fetchFileByTicket(location: string, signal?: AbortSignal): Promise<Blob> {
  return service.get<unknown, Blob>(location, { baseURL: '', responseType: 'blob', signal })
}

/** 知识技能点覆盖率：`GET /resource/coverage`（分子分母与不可计算原因一并返回）。 */
export function getCoverage(params: CoverageQuery = {}, signal?: AbortSignal): Promise<CoverageVO> {
  return service.get<unknown, CoverageVO>('/resource/coverage', { params, signal })
}

/** 课程更新建议列表：`GET /resource/course-suggestions`，返回纯数组。 */
export function listSuggestions(
  params: SuggestionQuery = {},
  signal?: AbortSignal,
): Promise<SuggestionVO[]> {
  return service.get<unknown, SuggestionVO[]>('/resource/course-suggestions', { params, signal })
}

/** 提交建议：`POST /resource/course-suggestions` → `{ suggestionId }`（提交人取自身份头）。 */
export function submitSuggestion(request: SuggestionRequest): Promise<{ suggestionId: string }> {
  return service.post<unknown, { suggestionId: string }>('/resource/course-suggestions', request)
}

/**
 * 审批建议：`POST /resource/course-suggestions/{id}/review`。
 *
 * <p>后端绑定的是 `SuggestionRequest`，但只读取 `decision` / `reason`；这里用生成的
 * `ReviewRequest`（恰好这两个字段）表达「动作 + 理由」，不传提交人/审批人。
 */
export function reviewSuggestion(id: string, request: ReviewRequest): Promise<void> {
  return service.post<unknown, void>(
    `/resource/course-suggestions/${encodeURIComponent(id)}/review`,
    request,
  )
}
