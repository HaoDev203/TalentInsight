package com.njuit.ti.system.interfaces.dto;

/**
 * 账号启停请求（`PUT /system/users/{id}/status`；REQ-33、AC-40）。
 *
 * <p><b>只收「目标状态」，不收「动作」</b>：报文写 {@code enabled=true/false} 而不是
 * {@code action=enable|disable}，重试同一个请求两次的结果恒定（幂等）。动作式报文在超时重发时
 * 会把「停用」执行两遍，而第二遍通常没人再看。
 *
 * <p>用包装类型 {@code Boolean} 而不是 {@code boolean}：缺字段与 {@code false} 必须能区分——
 * 前者是报文写错（40001），后者是「要停用」。若用基本类型，漏传 {@code enabled} 会被静默当成
 * 「停用」，这是最危险的一种默认值。
 */
public record UserStatusRequest(Boolean enabled) {
}
