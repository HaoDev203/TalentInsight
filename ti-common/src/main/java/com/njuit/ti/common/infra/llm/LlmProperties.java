package com.njuit.ti.common.infra.llm;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 模型客户端外置配置（tasks 5.5.2「超时/重试/熔断阈值外置」）。
 *
 * <p>全部给可用默认值，但 {@code baseUrl} 默认空——<b>未配置即显式降级</b>，
 * 不假装调用成功（BI-09）。生产不配 LLM 时行为与 5.1 的占位实现一致，
 * 「先把项目跑起来」的已验收链路不变；配上 {@code ti.llm.base-url} 才真正发请求。
 */
@ConfigurationProperties(prefix = "ti.llm")
public class LlmProperties {

    /** 模型服务地址；为空表示未接入，客户端直接返回 unavailable。 */
    private String baseUrl = "";

    /**
     * 总开关（v3.0 新增，REQ-47）。默认 {@code true}：老部署没有这个键时行为不变。
     *
     * <p>{@code false} 时客户端**在发请求前**直接降级——不是「配了但慢」，是「明确不该调」。
     * 页面上的「停用」必须真的停机，不能用清空地址来模拟：清空地址的表达是「没配」，
     * 与「配好了但暂时停用」是两件事，运维排障时要能分辨。
     */
    private boolean enabled = true;

    /**
     * 模型名（如 {@code deepseek-chat}、{@code qwen2.5:7b}）。
     *
     * <p>OpenAI 兼容接口的 {@code model} 是必填项，缺了连请求都构造不出来。
     * 默认空——<b>未配置即显式降级</b>，不去猜一个「大概能用」的模型名：
     * 猜错的表现是 404 或答非所问，比「没配置」难排查得多。
     */
    private String model = "";

    /** 可选鉴权头值；为空时不加 Authorization 头。 */
    private String apiKey = "";

    /** 单次请求超时（毫秒）。 */
    private long timeoutMs = 3000;

    /** 可重试故障的最大重试次数（不含首次）。 */
    private int maxRetries = 2;

    /** 连续失败达到该次数后打开熔断。 */
    private int circuitThreshold = 5;

    /** 熔断打开的冷却时长（毫秒），到期后半开重试。 */
    private long circuitCooldownMs = 30000;

    /** fake-llm profile 下固定返回的内容。 */
    private String fakeResponse = "{\"items\":[]}";

    public boolean isConfigured() {
        return baseUrl != null && !baseUrl.isBlank();
    }

    /** 地址 + 模型名齐备才算可用：缺一项都不构成一次合法调用。 */
    public boolean isUsable() {
        return isConfigured() && model != null && !model.isBlank();
    }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }
    public long getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(long timeoutMs) { this.timeoutMs = timeoutMs; }
    public int getMaxRetries() { return maxRetries; }
    public void setMaxRetries(int maxRetries) { this.maxRetries = maxRetries; }
    public int getCircuitThreshold() { return circuitThreshold; }
    public void setCircuitThreshold(int circuitThreshold) { this.circuitThreshold = circuitThreshold; }
    public long getCircuitCooldownMs() { return circuitCooldownMs; }
    public void setCircuitCooldownMs(long circuitCooldownMs) { this.circuitCooldownMs = circuitCooldownMs; }
    public String getFakeResponse() { return fakeResponse; }
    public void setFakeResponse(String fakeResponse) { this.fakeResponse = fakeResponse; }
}
