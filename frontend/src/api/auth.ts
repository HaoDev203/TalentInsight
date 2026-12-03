import type { LoginRequest, LoginResponse, MeResponse } from '@/types/api.generated'
import service, { unavailable } from './request'
import { useUserStore } from '@/stores/user'

/**
 * 认证客户端（tasks 6.1.1）：只对应 `AuthController` 的两个真实端点。
 *
 * <p><b>路径前缀是 `/system/auth` 而不是 `/auth`</b>：与系统域其余端点同挂
 * `/api/v1/system`（baseURL 已含 `/api/v1`），网关按服务名路由。
 *
 * <p><b>错误文案不由这里写。</b>后端对「账号不存在 / 密码错 / 停用账号」返回逐字相同
 * 的文案（防用户名枚举），`request.ts` 按业务码统一 Toast；本文件不 try/catch、
 * 不吞掉 rejection，也不在失败时返回一个假的成功态。
 */

/** 登录：`POST /system/auth/login` → `LoginResponse`。 */
export function login(payload: LoginRequest): Promise<LoginResponse> {
  return service.post<unknown, LoginResponse>('/system/auth/login', payload)
}

/** 当前会话：`GET /system/auth/me` → `MeResponse`（不含令牌，身份来自网关注入的头）。 */
export function me(signal?: AbortSignal): Promise<MeResponse> {
  return service.get<unknown, MeResponse>('/system/auth/me', { signal })
}

/**
 * 退出登录：**后端没有 `/logout` 端点**，这里只清前端会话，不发 HTTP 请求、
 * 不拼一个不存在的 URL、也不假装服务端已吊销令牌。跳转由调用方（AdminLayout）负责。
 */
export function logout(): void {
  useUserStore().clear()
}

/** 后端未提供改密端点（`AuthController` 只有 login / me；tasks 6.11.6 尚未落 Controller）。 */
export const CHANGE_PASSWORD_UNAVAILABLE = '后端未提供改密端点（/system/auth 下仅 login 与 me）'

/**
 * 改密：显式不可用，供 `ProfileView` 后续接入时调用即得到明确原因。
 * 不返回假成功、不发请求、不静默 no-op。
 */
export function changePassword(): never {
  return unavailable(CHANGE_PASSWORD_UNAVAILABLE)
}
