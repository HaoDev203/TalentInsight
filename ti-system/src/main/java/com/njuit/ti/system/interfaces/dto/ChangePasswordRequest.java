package com.njuit.ti.system.interfaces.dto;

/**
 * 本人改密请求（`PUT /system/auth/password`；REQ-51、AC-76/77、plan 6.2）。
 *
 * <p><b>没有 {@code userId} 字段，这是刻意的。</b>身份只从网关注入的 {@code X-User-Id} 取——
 * 报文里一旦留出用户标识，这个端点就同时成了「改别人密码」的接口，而权限判定会退化成
 * 「后端有没有记得校验」。DTO 里没有这个字段，客户端传了也进不来（Jackson 默认忽略未知字段）。
 *
 * <p><b>没有 {@code confirmPassword}</b>：两次输入是否一致是输入体验问题，不是契约问题。
 * 放进契约会引出「谁说了算」——后端校验它就得回答「不一致报哪个码」，而这类错误
 * 前端已经能在提交前拦掉，且拦掉时还能把焦点放回输入框。前端比对、后端只收终值。
 *
 * <p><b>不做 {@code @NotBlank}</b>：空值要区分「原密码为空」与「新口令为空」两种文案
 * （AC-77 要求可读原因），注解只能给一条通用话术；且校验顺序固定为「先原密码、后新口令」，
 * 交给应用服务按序判断比让注解先拦一道更可控。
 */
public record ChangePasswordRequest(String oldPassword, String newPassword) {
}
