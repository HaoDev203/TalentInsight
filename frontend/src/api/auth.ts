import type {
  ChangePasswordRequest,
  LoginRequest,
  LoginResponse,
  MeResponse,
} from '@/types/api.generated'
import service from './request'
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

/**
 * 本人改密：`PUT /system/auth/password`（REQ-51、AC-76/77；plan 6.2、tasks 6.11.10）。
 *
 * <p><b>报文里没有 userId</b>：后端只认网关注入的 `X-User-Id`，这里传了也没用；
 * 契约类型 `ChangePasswordRequest` 因此只有两个字段，谁想「顺手带上用户标识」会在编译期被挡住。
 *
 * <p><b>成功后后端不返回令牌、也不吊销旧令牌</b>（P-99）：所以本函数只负责发请求，
 * 「清本地会话 + 跳登录」由调用方决定——把跳转写进 API 客户端，会让「改密」与「登出」
 * 在将来某次复用里变成两件分不开的事。
 *
 * <p>失败一律 reject 交给 `request.ts` 统一提示（后端文案是「原密码错误」「新口令长度需在 8~64 之间」，
 * 页面直接显示原话，不再包一层「保存失败」）。
 */
export function changePassword(payload: ChangePasswordRequest): Promise<void> {
  return service.put<unknown, void>('/system/auth/password', payload)
}
