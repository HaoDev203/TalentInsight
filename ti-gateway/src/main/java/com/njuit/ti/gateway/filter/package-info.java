/**
 * 网关过滤器：追踪标识、请求头改写与 JWT 校验（plan 7.1、3.3 R4）。
 *
 * <p>两个已落地件，顺序固定：
 * <ol>
 *   <li>{@code TraceIdGatewayFilter}（tasks 1.4.4）：{@code HIGHEST_PRECEDENCE}——
 *       入站取或生成 traceId、转发前注入下游、回写响应头，并打一行带 traceId 的访问日志；</li>
 *   <li>{@code JwtGatewayFilter}（tasks 4.1.3/4.1.4）：{@code HIGHEST_PRECEDENCE + 1}——
 *       验签、<b>先剥客户端自带的 {@code X-User-*} 再注入</b>、白名单只放登录与健康检查、
 *       令牌原文不下传。放在 traceId 之后，是为了让 401 那条响应也带 traceId。</li>
 * </ol>
 *
 * <p><b>约束一：本包不得引用 {@code com.njuit.ti.common.web}</b>（该子包挂 Servlet 类型，
 * ArchUnit 第 ⑥ 条 / P-10）；可复用 {@code common.trace}、{@code common.security}、
 * {@code common.enums} 的纯工具与枚举。
 *
 * <p><b>约束二：中文不能进 HTTP 头</b>（P-56，真机抓包）。头按 ISO-8859-1 编码，Netty 会把中文
 * 替换成 {@code '?'}——所以 {@code X-User-Data-Scope} 传的是 {@code DataScope} 的<b>枚举名</b>，
 * 不是 {@code sys_role.data_scope} 的中文值。
 *
 * <p>依据：plan 2.6 工程目录结构（结构约束 S-01~S-06）、plan 7.1 认证与授权模型。
 */
package com.njuit.ti.gateway.filter;
