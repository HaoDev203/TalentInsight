import type { AxiosProgressEvent } from 'axios'
import type {
  FieldMappingRequest,
  FieldMappingSuggestionVO,
  ImportRowResultVO,
  ImportTaskCreateResponse,
  ImportTaskVO,
  ManualPostRequest,
  ManualPostResponse,
} from '@/types/api.generated'
import service, { type PageParams, type PageResult } from './request'

export type { AxiosProgressEvent }

/**
 * 数据导入客户端（tasks 6.x）：`ImportTaskController` 四端点 + `PostController` 的人工补录。
 *
 * <p><b>两个服务间内部端点刻意不封装</b>：
 * `POST /collection/posts:ingest`（`IngestController`）与
 * `PUT /collection/posts/skill-extract-status`（`PostController` 内部回写）
 * 都要求服务间令牌、网关不转发，前端角色令牌一律 40301。给它们各写一个 client
 * 只会造出两个永远调不通的按钮。
 *
 * <p>上传用 `FormData`：后端 `create` 收的是 `@RequestParam("file") MultipartFile`
 * 加 `sourceChannel` / `collectedAt`，不是 JSON。
 */

/** 逐行结果查询参数。 */
export interface RowQueryParams extends PageParams {
  status?: string
}

/**
 * 受理上传：`POST /collection/import-tasks`（multipart/form-data）。
 *
 * <p>进度回调原样透传给 axios；**不手动设 `Content-Type`**——设成
 * `multipart/form-data` 会丢掉 boundary，Spring 就收不到文件。
 */
export function createTask(
  form: FormData,
  onUploadProgress?: (event: AxiosProgressEvent) => void,
): Promise<ImportTaskCreateResponse> {
  return service.post<unknown, ImportTaskCreateResponse>('/collection/import-tasks', form, {
    onUploadProgress,
  })
}

/** 任务状态与进度：`GET /collection/import-tasks/{id}`（前端轮询用）。 */
export function getProgress(taskId: string, signal?: AbortSignal): Promise<ImportTaskVO> {
  return service.get<unknown, ImportTaskVO>(
    `/collection/import-tasks/${encodeURIComponent(taskId)}`,
    { signal },
  )
}

/** 提交字段映射：`PUT /collection/import-tasks/{id}/field-map`，返回推进后的任务状态。 */
export function submitFieldMap(
  taskId: string,
  request: FieldMappingRequest,
): Promise<ImportTaskVO> {
  return service.put<unknown, ImportTaskVO>(
    `/collection/import-tasks/${encodeURIComponent(taskId)}/field-map`,
    request,
  )
}

/**
 * 字段映射建议（**T-05**，ai-prompts §5）：`POST /collection/import-tasks/{id}/field-map/suggest`。
 *
 * <p><b>为什么是 POST</b>：这一次会真的发一次模型请求、消耗额度，结果也不是幂等资源
 * （同一文件两次调用的理由可能不同）。用 GET 会被浏览器缓存，也会被任何一次页面刷新
 * 重复触发——额度就这么花掉了。后端路由同样声明为 POST，两端口径一致。
 *
 * <p><b>建议不等于提交</b>：拿到结果只填进映射面板，用户点「下一步」才走
 * `submitFieldMap`。错误映射一旦生效会直接污染来源三要素，所以这一步必须留人工确认。
 */
export function suggestFieldMap(taskId: string): Promise<FieldMappingSuggestionVO> {
  return service.post<unknown, FieldMappingSuggestionVO>(
    `/collection/import-tasks/${encodeURIComponent(taskId)}/field-map/suggest`,
  )
}

/** 逐行结果：`GET /collection/import-tasks/{id}/rows`，四字段分页出参。 */
export function getRows(
  taskId: string,
  params: RowQueryParams = {},
  signal?: AbortSignal,
): Promise<PageResult<ImportRowResultVO>> {
  return service.get<unknown, PageResult<ImportRowResultVO>>(
    `/collection/import-tasks/${encodeURIComponent(taskId)}/rows`,
    { params, signal },
  )
}

/** 人工补录单条：`POST /collection/posts`（渠道由服务端强制为「手工补录」）。 */
export function manualEntry(request: ManualPostRequest): Promise<ManualPostResponse> {
  return service.post<unknown, ManualPostResponse>('/collection/posts', request)
}
