import type {
  AiConfigUpdateRequest,
  OpLogVO,
  RoleAssignRequest,
  RoleVO,
  UserPageVO,
  UserRequest,
  UserVO,
} from '@/types/api.generated'
import service, { type PageParams } from './request'

/**
 * 系统域客户端：`UserController`、`RoleController`、`AuditController` 的真实端点。
 *
 * <p><b>`/system/params` 已整块裁撤（spec v3.13）</b>：页面（参数与字典）与
 * `GET /api/v1/system/params` 一并删除，参数数据仍在 `sys_param`（`ai.llm.*` 由
 * `/system/ai-config` 读写）。**这里不留占位函数**——没有调用方，留一个
 * `listParams` 只会让下一个人以为「接口快好了」。
 *
 * <p><b>改密不在本文件（v5.10 起已在 `auth.ts` 真实现）</b>：端点挂在 `/system/auth/password`，
 * 但它是「本人操作」而不是「系统管理」，与 login / me 同属认证链路，故与它们放在一起。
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

/**
 * 保存 AI 模型配置：`PUT /system/ai-config`（tasks 6.11.8、spec REQ-47、plan 6.2）。
 *
 * <p><b>写接口在 system、读接口在 analysis</b>：`sys_param` 的写权限只在 `ti_system`，
 * 而配置的真实消费者是 `ti_analysis`。页面把两者拼起来，接口层各归各的域。
 *
 * <p><b>为什么它不是通用的 `PUT /system/params`。</b>那会把「任意参数键可写」一次放开，
 * 而参数的确认流程（`isConfirmed`）与审计尚未实现（P-66；参数页已于 v3.13 裁撤，
 * 参数自此没有任何界面入口）。本函数只认五个 `ai.llm.*` 键，<b>写不进去别的参数</b>。
 *
 * @param request `apiKey` 留空表示保持不变；要清空须显式 `clearApiKey: true`
 */
export function putAiConfig(
  request: AiConfigUpdateRequest,
): Promise<{ saved: boolean; keys: string[]; effectiveAfterSeconds: number }> {
  return service.put('/system/ai-config', request)
}
