import type {
  OpLogVO,
  ParamVO,
  RoleAssignRequest,
  RoleVO,
  UserPageVO,
  UserRequest,
  UserVO,
} from '@/types/api.generated'
import service, { type PageParams } from './request'

/**
 * 系统域客户端：`UserController`、`RoleController`、`ParamController`、
 * `AuditController` 的真实端点。
 *
 * <p><b>两处刻意不做</b>：
 * <ul>
 *   <li>`PUT /system/params` 不做：`ParamController` 本期只读（P-66），
 *       参数变更的留痕归后续阶段，这里不提前造一个写接口；</li>
 *   <li>改密没有端点，登记在 `auth.ts` 的 `changePassword`。</li>
 * </ul>
 * 不提供函数就不会有人误以为它们可用。
 *
 * <p><b>权限申请与授权审批已整块裁撤（spec v2.7）</b>：`/system/perm-requests`
 * 从未有 Controller，前端也不再保留「显式不可用」的占位函数——占位函数的意义是
 * 让调用方拿到原因，而此刻已没有调用方（页面一并删除）。留一个没人调的
 * `listApprovals()` 只会让下一个人以为「接口快好了」。
 */

export interface OpLogQueryParams {
  /** 本次最多看多少条；缺省由服务端取 200，上限 1000 */
  limit?: number
}

/** 账号列表：`GET /system/users`，出参是两字段 `{list,total}`（`UserPageVO`）。 */
export function listUsers(params: PageParams = {}, signal?: AbortSignal): Promise<UserPageVO> {
  return service.get<unknown, UserPageVO>('/system/users', { params, signal })
}

/** 新建账号：`POST /system/users` → `{ userId }`。 */
export function createUser(request: UserRequest): Promise<{ userId: string }> {
  return service.post<unknown, { userId: string }>('/system/users', request)
}

/** 全量替换账号角色：`PUT /system/users/{id}/roles`（空集合由服务端 40001）。 */
export function assignRoles(id: string, request: RoleAssignRequest): Promise<void> {
  return service.put<unknown, void>(`/system/users/${encodeURIComponent(id)}/roles`, request)
}

/**
 * 启用 / 停用账号：`PUT /system/users/{id}/status`，回执是更新后的 `UserVO`。
 *
 * <p>停用是「删账号」的唯一形态（账号不物理删除，审计日志要能指回操作人）。
 * 服务端对两条规则返回 40001：系统管理员（超管）不可停用、不可停用当前登录账号；
 * 前端禁用按钮只是少点一次无效请求，真正的边界在服务端。
 */
export function updateUserStatus(id: string, enabled: boolean): Promise<UserVO> {
  return service.put<unknown, UserVO>(`/system/users/${encodeURIComponent(id)}/status`, { enabled })
}

/** 六角色清单：`GET /system/roles`，返回纯数组（无分页字段）。 */
export function listRoles(signal?: AbortSignal): Promise<RoleVO[]> {
  return service.get<unknown, RoleVO[]>('/system/roles', { signal })
}

/**
 * 按参数键批量读取：`GET /system/params?keys=...`。
 * `keys` 后端**必填**（逗号分隔）；传空数组会由服务端 40001，前端不预填、
 * 不折成「读全表」。
 */
export function listParams(keys: string | string[], signal?: AbortSignal): Promise<ParamVO[]> {
  return service.get<unknown, ParamVO[]>('/system/params', {
    params: { keys: Array.isArray(keys) ? keys.join(',') : keys },
    signal,
  })
}

/** 审计查询：`GET /system/op-logs`，返回纯数组（默认最近 200 条）。 */
export function listOpLogs(
  params: OpLogQueryParams = {},
  signal?: AbortSignal,
): Promise<OpLogVO[]> {
  return service.get<unknown, OpLogVO[]>('/system/op-logs', { params, signal })
}

/** 导出审计日志 CSV：`GET /system/op-logs/export`，非信封响应，`responseType: 'blob'`。 */
export function exportOpLogs(
  params: OpLogQueryParams = {},
  signal?: AbortSignal,
): Promise<Blob> {
  return service.get<unknown, Blob>('/system/op-logs/export', {
    params,
    responseType: 'blob',
    signal,
  })
}
