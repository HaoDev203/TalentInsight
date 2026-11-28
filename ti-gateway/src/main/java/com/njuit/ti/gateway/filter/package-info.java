/**
 * 网关过滤器：追踪标识、请求头改写与 JWT 校验（plan 7.1、3.3 R4）。
 *
 * <p>已落地 {@code TraceIdGatewayFilter}（tasks 1.4.4）：入站取或生成 traceId、
 * 转发前注入下游、回写响应头，并打一行带 traceId 的访问日志。JWT 校验见 tasks 4.1.4。
 *
 * <p><b>约束</b>：本包不得引用 {@code com.njuit.ti.common.web}（该子包挂 Servlet 类型，
 * ArchUnit 第 ⑥ 条 / P-10）；可复用 {@code common.trace}、{@code common.security} 的纯工具类。
 *
 * <p>依据：plan 2.6 工程目录结构（结构约束 S-01~S-06）。
 */
package com.njuit.ti.gateway.filter;
