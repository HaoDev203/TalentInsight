package com.njuit.ti.common.infra.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.njuit.ti.common.task.AiTaskContext;
import com.njuit.ti.common.trace.TraceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 真实模型客户端（tasks 5.5.2 / 5.5.8；plan 5.3、BI-09、TR-03、D-42、D-43）。
 *
 * <p><b>所有故障走同一降级出口</b>：超时、429、5xx、非法响应、解析失败、传输异常，
 * 一律返回 {@link ExtractResult#unavailable(String)}，<b>绝不向业务层抛异常</b>。
 * 原因文案带故障类型与 traceId——不同故障在业务侧的处理完全相同（先入库标未抽取、后补抽），
 * traceId 是排障时唯一需要区分的东西（plan 变更记录 v0.2 的 AI 裁决）。
 *
 * <p><b>配置每次调用重新取</b>（v3.0、D-42）：字段来自 {@link LlmConfigSource#current()}，
 * 而不是构造时捕获。默认源返回启动期绑定的那份 {@code LlmProperties}（行为与 v3.0 之前一致）；
 * `ti-analysis` 换成读库源后，页面改配置最长 30 秒即可生效，无需重启。
 *
 * <p><b>配置指纹变化时清零熔断。</b>换了模型/地址还把旧模型的连续失败记到新配置头上，
 * 会让「刚配好就熔断」变成一个看起来像配置错误、实际是状态串了的故障。
 *
 * <p><b>用量埋点在这里做</b>（D-43）：一次调用恰好一行，成功与降级都上报。写用量失败只记日志，
 * 不影响调用结果——计量是旁路，不能反噬主流程。
 *
 * <p>未配置 {@code ti.llm.base-url}、未配置 {@code ti.llm.model}、总开关关闭、或请求未携带
 * 提示词正文时直接降级，<b>不发请求、不假装成功</b>。
 */
public final class HttpLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(HttpLlmClient.class);

    /** 报文拼装与响应解析共用；不注入 Spring 的 ObjectMapper，避免这一层依赖容器。 */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final LlmConfigSource source;
    private final LlmTransport transport;
    private final LlmUsageSink usageSink;
    private final AtomicInteger consecutiveFailures = new AtomicInteger();
    private volatile long circuitOpenUntil = 0L;

    /** 上一次看到的配置指纹；变化时清零熔断状态（见类注释）。 */
    private volatile String configFingerprint = "";

    /** 生产构造：使用 JDK HttpClient + 空用量上报（其余五个服务的常态）。 */
    public HttpLlmClient(LlmProperties properties) {
        this(new StaticLlmConfigSource(properties));
    }

    /** 生产构造（v3.0）：配置可来自库，用量上报到实现方。 */
    public HttpLlmClient(LlmConfigSource source) {
        this(source, defaultTransport(source), LlmUsageSink.NOOP);
    }

    /** 生产构造（v3.0）：动态配置 + 用量上报（自动配置走这一条）。 */
    public HttpLlmClient(LlmConfigSource source, LlmUsageSink usageSink) {
        this(source, defaultTransport(source), usageSink);
    }

    /** 测试构造：注入假传输以模拟超时 / 429 / 5xx（行为与 v3.0 之前完全一致）。 */
    public HttpLlmClient(LlmProperties properties, LlmTransport transport) {
        this(new StaticLlmConfigSource(properties), transport, LlmUsageSink.NOOP);
    }

    /** 完整构造：动态配置 + 假传输 + 用量上报（单测用）。 */
    public HttpLlmClient(LlmConfigSource source, LlmTransport transport, LlmUsageSink usageSink) {
        this.source = java.util.Objects.requireNonNull(source, "配置源不能为空");
        this.transport = java.util.Objects.requireNonNull(transport, "传输不能为空");
        this.usageSink = usageSink == null ? LlmUsageSink.NOOP : usageSink;
    }

    @Override
    public ExtractResult call(LlmRequest request) {
        long startedAt = System.nanoTime();
        LlmProperties properties = source.current();
        resetCircuitIfConfigChanged(properties);

        if (!properties.isConfigured()) {
            return reject("未配置 ti.llm.base-url");
        }
        if (!properties.isUsable()) {
            return reject("未配置 ti.llm.model（OpenAI 兼容接口必填）");
        }
        if (!properties.isEnabled()) {
            return reject("模型调用已停用（ai.llm.enabled=false）");
        }
        if (request.promptText() == null || request.promptText().isBlank()) {
            // 显式失败：只发 templateId 时模型不知道要做什么，回了也是瞎编，
            // 那种「看起来有输出、其实全是猜」的结果比没有结果更难发现。
            return reject("请求未携带提示词正文（templateId=" + request.templateId() + "）");
        }
        if (System.currentTimeMillis() < circuitOpenUntil) {
            return reject("circuit-open（熔断冷却中）");
        }

        String payload = buildPayload(request, properties);
        String lastReason = "未知故障";
        int attempts = Math.max(1, properties.getMaxRetries() + 1);
        Integer[] tokens = null;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                LlmTransport.LlmHttpResponse response =
                        transport.send(payload, properties.getTimeoutMs());
                if (response.status() >= 200 && response.status() < 300
                        && response.body() != null && !response.body().isBlank()) {
                    String content = contentOf(response.body());
                    tokens = usageOf(response.body());
                    consecutiveFailures.set(0);
                    circuitOpenUntil = 0L;
                    report(request, properties, startedAt, tokens, null);
                    return ExtractResult.ok(content);
                }
                lastReason = "http-" + response.status();
                if (response.status() >= 400 && response.status() < 500
                        && response.status() != 429) {
                    break; // 4xx（非限流）是请求本身的问题，重试没有意义
                }
            } catch (Exception e) {
                lastReason = e.getClass().getSimpleName()
                        + (e.getMessage() == null ? "" : ":" + e.getMessage());
            }
        }
        int failures = consecutiveFailures.incrementAndGet();
        if (failures >= Math.max(1, properties.getCircuitThreshold())) {
            circuitOpenUntil = System.currentTimeMillis()
                    + Math.max(0, properties.getCircuitCooldownMs());
            log.warn("模型客户端熔断打开：连续失败 {} 次，冷却 {}ms", failures,
                    properties.getCircuitCooldownMs());
        }
        return degrade(request, properties, startedAt, lastReason);
    }

    /**
     * OpenAI 兼容报文：{@code {model, messages:[system=模板正文, user=输入 JSON], temperature:0}}。
     *
     * <p>用 Jackson 拼而不是字符串拼接：JD 正文里的引号、换行、反斜杠一旦转义错，
     * 服务端会返回 400，而错误信息只会是「参数不合法」，排查成本极高。
     * {@code temperature=0} 是为了同一批数据重算得到同一结论（与 MET 的
     * {@code calculatorVersion} 同一诉求：结论要可复现）。
     */
    private String buildPayload(LlmRequest request, LlmProperties properties) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("model", properties.getModel());
        ArrayNode messages = root.putArray("messages");
        messages.addObject().put("role", "system").put("content", request.promptText());
        messages.addObject().put("role", "user").put("content", request.inputJson());
        root.put("temperature", 0);
        return root.toString();
    }

    /** 只认标准位置；取不到就报错，不把整个响应体当内容返回（那会把错误对象喂给业务解析）。 */
    private static String contentOf(String body) throws IOException {
        JsonNode content = MAPPER.readTree(body)
                .path("choices").path(0).path("message").path("content");
        if (!content.isTextual() || content.asText().isBlank()) {
            throw new IOException("响应缺少 choices[0].message.content");
        }
        return content.asText();
    }

    /**
     * 解析 {@code usage}；**缺失时返回 null 而不是 0**（见 {@link LlmUsageRecord}）。
     *
     * <p>顺序固定为 {@code [prompt, completion, total]}；任一字段非整数即整体视为「未提供」——
     * 只拿到两个数就去拼第三个，会让总量凭空多出一部分，比承认「没数」更糟。
     */
    private static Integer[] usageOf(String body) {
        try {
            JsonNode usage = MAPPER.readTree(body).path("usage");
            if (!usage.isObject()) {
                return null;
            }
            JsonNode prompt = usage.path("prompt_tokens");
            JsonNode completion = usage.path("completion_tokens");
            JsonNode total = usage.path("total_tokens");
            if (!prompt.isInt() || !completion.isInt() || !total.isInt()) {
                return null;
            }
            return new Integer[]{prompt.asInt(), completion.asInt(), total.asInt()};
        } catch (Exception e) {
            // 解析失败等于「没有 usage」：正文已经拿到了，不能因为统计字段坏了就让调用失败
            log.debug("响应 usage 解析失败，按未提供处理：{}", e.getMessage());
            return null;
        }
    }

    private ExtractResult degrade(LlmRequest request, LlmProperties properties,
                                  long startedAt, String reason) {
        String tagged = reason + " | traceId=" + TraceContext.current();
        log.info("模型调用降级：{}", tagged);
        report(request, properties, startedAt, null, tagged);
        return ExtractResult.unavailable(tagged);
    }

    /**
     * 前置校验拦截：**没有发出任何请求，因此不计入用量**。
     *
     * <p>「未配置地址」「开关关闭」「缺提示词正文」「熔断短路」都不是一次调用尝试，
     * 把它们写进 {@code ai_call_log} 会让「近 7 日调用次数」虚高，而那个数字是页面给
     * 管理员看的主要指标之一。**真正的失败**（超时、429、5xx、解析失败）才走
     * {@link #degrade} 并落一行——那种情况确实发过请求、确实可能计费。
     */
    private ExtractResult reject(String reason) {
        String tagged = reason + " | traceId=" + TraceContext.current();
        log.info("模型调用跳过：{}", tagged);
        return ExtractResult.unavailable(tagged);
    }

    /** 上报用量；**任何异常都吞掉**——计量是旁路，不得反噬主流程。 */
    private void report(LlmRequest request, LlmProperties properties, long startedAt,
                        Integer[] tokens, String reason) {
        long latencyMs = (System.nanoTime() - startedAt) / 1_000_000L;
        try {
            usageSink.record(new LlmUsageRecord(
                    LlmUsageRecord.sceneOf(request.templateId()),
                    properties.getModel(),
                    tokens == null ? null : tokens[0],
                    tokens == null ? null : tokens[1],
                    tokens == null ? null : tokens[2],
                    latencyMs,
                    reason == null,
                    reason,
                    AiTaskContext.current()));
        } catch (Exception e) {
            log.warn("用量上报失败（不影响本次调用结果）：{}", e.toString());
        }
    }

    /**
     * 配置指纹（地址 + 模型 + 密钥 + 超时）变化时清零熔断与失败计数。
     *
     * <p>不加锁：最坏情况是两个并发调用同时判定「变了」并各自清零，结果仍是清零后的状态，
     * 不会出现「该清没清」。反过来给 {@code call()} 加锁会让所有模型调用串行化，代价远大于收益。
     */
    private void resetCircuitIfConfigChanged(LlmProperties properties) {
        String fingerprint = properties.getBaseUrl() + '|' + properties.getModel() + '|'
                + properties.getApiKey() + '|' + properties.getTimeoutMs() + '|'
                + properties.isEnabled();
        if (!fingerprint.equals(configFingerprint)) {
            configFingerprint = fingerprint;
            consecutiveFailures.set(0);
            circuitOpenUntil = 0L;
        }
    }

    /**
     * 默认传输：**每次发送时**从配置源取地址与密钥。
     *
     * <p>若在构造时把 URI 定下来，热加载就只能改模型名、改不了地址——而换地址是配置页最常见的动作。
     * {@code HttpClient} 本身可以复用（它不绑定目标地址），故只建一次。
     */
    private static LlmTransport defaultTransport(LlmConfigSource source) {
        HttpClient client = HttpClient.newBuilder().build();
        return (json, timeoutMs) -> {
            LlmProperties current = source.current();
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(current.getBaseUrl()))
                    .timeout(Duration.ofMillis(Math.max(1, timeoutMs)))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
            String apiKey = current.getApiKey();
            if (apiKey != null && !apiKey.isBlank()) {
                builder.header("Authorization", "Bearer " + apiKey);
            }
            HttpResponse<String> response = client.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new LlmTransport.LlmHttpResponse(response.statusCode(), response.body());
        };
    }
}
