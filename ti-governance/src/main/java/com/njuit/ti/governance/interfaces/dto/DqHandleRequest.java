package com.njuit.ti.governance.interfaces.dto;

/**
 * 处理台账请求（`POST /dq-issues/{id}/handle`；plan 6.2；tasks 4.3.4）。
 *
 * <p>处理人**不在报文里**：由 `AuthContext` 取（tasks 4.3.6 对映射确认已写死同一口径）。
 * 让前端传 `handlerId`，等于允许「以自己的名义替别人结案」，而 `handler_id` 正是追责依据。
 *
 * @param action 目标状态：处理中 / 已处理 / 已忽略；「待处理」是初态，传了报 40001
 * @param remark 处理结论；结案必填（为什么处理、为什么可以忽略），认领时可空
 */
public record DqHandleRequest(String action, String remark) {
}
