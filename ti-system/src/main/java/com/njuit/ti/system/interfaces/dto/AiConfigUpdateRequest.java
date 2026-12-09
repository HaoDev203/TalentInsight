package com.njuit.ti.system.interfaces.dto;

/**
 * 模型配置保存请求（`PUT /api/v1/system/ai-config`；spec REQ-47、plan 6.2）。
 *
 * <p><b>{@code apiKey} 为空串/null 表示「保持不变」，不是「清空」。</b>页面回显的只有尾号，
 * 用户不可能也**不应该**把完整密钥重新输一遍；若把「留空」理解成清空，每次改超时都会顺手
 * 把密钥删掉——这是最容易发生、也最难解释的一种数据丢失。
 *
 * <p><b>怎么清空密钥</b>：显式传 {@code clearApiKey=true}。多一个布尔值换「不会误删」，
 * 值这个代价。
 *
 * <p><b>为什么没有 {@code maxRetries} 等阈值</b>：这些是可靠性参数，由部署期决定，
 * 放进页面会让「调大重试」变成一次误操作就能把对端打满。页面只读展示，不可改。
 *
 * @param baseUrl     接口地址（http/https）；空表示清空
 * @param model       模型名；空表示清空
 * @param apiKey      访问密钥；空表示保持不变（见 {@code clearApiKey}）
 * @param clearApiKey 是否清空已存密钥
 * @param enabled     总开关
 * @param timeoutMs   单次超时（毫秒）；null 表示不变更，正数才落库
 */
public record AiConfigUpdateRequest(
        String baseUrl,
        String model,
        String apiKey,
        boolean clearApiKey,
        Boolean enabled,
        Long timeoutMs) {
}
