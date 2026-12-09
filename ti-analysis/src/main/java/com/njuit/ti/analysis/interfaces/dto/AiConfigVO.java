package com.njuit.ti.analysis.interfaces.dto;

import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmConfigSource;
import com.njuit.ti.common.infra.llm.LlmProperties;

import java.util.Map;

/**
 * 模型配置视图（`GET /api/v1/analysis/ai-config`；plan 6.2、spec REQ-47/49、D-39 v3.0）。
 *
 * <p><b>v3.0 起读的是「合并后的生效配置」，不再是进程绑定的静态值。</b>字段来自
 * {@link LlmConfigSource#current()}（环境变量 > `sys_param` > 默认，逐字段合并）——
 * 配置页写库之后，这里必须能立刻反映出来，否则页面会显示一个「改了没生效」的旧值。
 *
 * <p><b>永远不推断。</b>未配置就原样给空串，<b>不补一个「大概能用」的默认模型名</b>——
 * 猜错的表现是 404 或答非所问，比「没配置」难排查得多。
 *
 * <p><b>密钥只给尾号。</b>{@code apiKeyMasked} 是唯一暴露密钥的位置：8 位以上留末 4 位，
 * 更短的一律整体掩码（短串留尾号等于泄露大半）。明文不进响应体。
 *
 * <p><b>为什么有 {@code clientKind}。</b>{@code fake-llm} profile 下容器里的客户端是
 * {@code FakeLlmClient}，模型根本没被调用过；若页面仍显示「已配置」，会让人以为链路通了。
 *
 * <p><b>为什么有 {@code sources}（v3.0 新增）。</b>逐字段来源是「能改不能改」的唯一依据：
 * 环境变量锁定的字段在页面上必须禁用并标注，否则用户会反复保存一个改不动的值。
 *
 * @param model               模型名
 * @param baseUrl             接口地址
 * @param apiKeyMasked        密钥掩码（未配置为空串）
 * @param configured          是否配了地址
 * @param usable              地址与模型名是否都齐备
 * @param clientKind          容器里真实的客户端实现类名
 * @param timeoutMs           单次请求超时（毫秒）
 * @param maxRetries          可重试故障的最大重试次数（不含首次）
 * @param circuitThreshold    熔断打开的连续失败阈值
 * @param circuitCooldownMs   熔断冷却时长（毫秒）
 * @param enabled             总开关
 * @param sources             逐字段来源：字段名 → 环境变量 / 数据库 / 默认 / 未配置 / 密钥不可用
 * @param keyWritable         密钥字段是否可写（需 {@code TI_SECRET_KEY} 已配置且未被环境变量锁定）
 * @param secretKeyConfigured 是否配了密钥加密密钥
 * @param effectiveAfterSeconds 配置保存后的生效延迟上限（秒）；0 表示当前实现不会热加载
 * @param usageNote           用量采集口径说明
 */
public record AiConfigVO(
        String model,
        String baseUrl,
        String apiKeyMasked,
        boolean configured,
        boolean usable,
        String clientKind,
        long timeoutMs,
        int maxRetries,
        int circuitThreshold,
        long circuitCooldownMs,
        boolean enabled,
        Map<String, String> sources,
        boolean keyWritable,
        boolean secretKeyConfigured,
        int effectiveAfterSeconds,
        String usageNote) {

    /**
     * 用量口径说明：改这一句等于改对外口径，别在别处另写一份。
     *
     * <p>**不再写「本期不采集」**——v3.0 已经有了记录表（`ai_call_log`），继续写那句就是
     * 页面在撒谎。但也不能只说「已采集」：token 明细在部分模型上缺失，这一点必须讲清楚，
     * 否则「合计比实际少」会被当成算错。
     */
    static final String USAGE_NOTE =
            "按每次调用一行记录（成功与降级都记），保留 180 天；"
                    + "部分模型不返回 token 明细，这些调用计入次数但不计入 token 合计";

    public static AiConfigVO of(LlmConfigSource source, LlmClient llm,
                                Map<String, String> sources,
                                boolean secretKeyConfigured, boolean keyWritable,
                                int effectiveAfterSeconds) {
        LlmProperties properties = source.current();
        return new AiConfigVO(
                nullToEmpty(properties.getModel()),
                nullToEmpty(properties.getBaseUrl()),
                mask(properties.getApiKey()),
                properties.isConfigured(),
                properties.isUsable(),
                llm == null ? "" : llm.getClass().getSimpleName(),
                properties.getTimeoutMs(),
                properties.getMaxRetries(),
                properties.getCircuitThreshold(),
                properties.getCircuitCooldownMs(),
                properties.isEnabled(),
                sources == null ? Map.of() : Map.copyOf(sources),
                keyWritable,
                secretKeyConfigured,
                effectiveAfterSeconds,
                USAGE_NOTE);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /** 8 位以上留末 4 位；空串与短串整体掩码，短串留尾号等于泄露大半。 */
    static String mask(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            return "";
        }
        if (apiKey.length() <= 8) {
            return "****";
        }
        return "****" + apiKey.substring(apiKey.length() - 4);
    }
}
