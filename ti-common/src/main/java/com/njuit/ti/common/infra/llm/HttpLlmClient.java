package com.njuit.ti.common.infra.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
 * 真实模型客户端（tasks 5.5.2；plan 5.3、BI-09、TR-03）。
 *
 * <p><b>所有故障走同一降级出口</b>：超时、429、5xx、非法响应、解析失败、传输异常，
 * 一律返回 {@link ExtractResult#unavailable(String)}，<b>绝不向业务层抛异常</b>。
 * 原因文案带故障类型与 traceId——不同故障在业务侧的处理完全相同（先入库标未抽取、后补抽），
 * traceId 是排障时唯一需要区分的东西（plan 变更记录 v0.2 的 AI 裁决）。
 *
 * <p><b>超时/重试/熔断阈值全部来自 {@link LlmProperties}</b>，代码里不写死数字。
 * 熔断用「连续失败计数 + 冷却期」，打开后直接短路，避免模型服务已挂时仍反复打满线程池。
 *
 * <p>未配置 {@code ti.llm.base-url}、未配置 {@code ti.llm.model}、或请求未携带提示词正文时
 * 直接降级，不发请求、不假装成功。三者都是「一调用就必然错」的状态，早失败比晚失败好排查。
 */
public final class HttpLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(HttpLlmClient.class);

    /** 报文拼装与响应解析共用；不注入 Spring 的 ObjectMapper，避免这一层依赖容器。 */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final LlmProperties properties;
    private final LlmTransport transport;
    private final AtomicInteger consecutiveFailures = new AtomicInteger();
    private volatile long circuitOpenUntil = 0L;

    /** 生产构造：使用 JDK HttpClient。 */
    public HttpLlmClient(LlmProperties properties) {
        this(properties, defaultTransport(properties));
    }

    /** 测试构造：注入假传输以模拟超时 / 429 / 5xx。 */
    public HttpLlmClient(LlmProperties properties, LlmTransport transport) {
        this.properties = properties;
        this.transport = transport;
    }

    @Override
    public ExtractResult call(LlmRequest request) {
        if (!properties.isConfigured()) {
            return unavailable("未配置 ti.llm.base-url");
        }
        if (!properties.isUsable()) {
            return unavailable("未配置 ti.llm.model（OpenAI 兼容接口必填）");
        }
        if (request.promptText() == null || request.promptText().isBlank()) {
            // 显式失败：只发 templateId 时模型不知道要做什么，回了也是瞎编，
            // 那种「看起来有输出、其实全是猜」的结果比没有结果更难发现。
            return unavailable("请求未携带提示词正文（templateId=" + request.templateId() + "）");
        }
        if (System.currentTimeMillis() < circuitOpenUntil) {
            return unavailable("circuit-open（熔断冷却中）");
        }
        String payload = buildPayload(request);
        String lastReason = "未知故障";
        int attempts = Math.max(1, properties.getMaxRetries() + 1);
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                LlmTransport.LlmHttpResponse response =
                        transport.send(payload, properties.getTimeoutMs());
                if (response.status() >= 200 && response.status() < 300
                        && response.body() != null && !response.body().isBlank()) {
                    String content = contentOf(response.body());
                    consecutiveFailures.set(0);
                    circuitOpenUntil = 0L;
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
        return unavailable(lastReason);
    }

    /**
     * OpenAI 兼容报文：{@code {model, messages:[system=模板正文, user=输入 JSON], temperature:0}}。
     *
     * <p>用 Jackson 拼而不是字符串拼接：JD 正文里的引号、换行、反斜杠一旦转义错，
     * 服务端会返回 400，而错误信息只会是「参数不合法」，排查成本极高。
     * {@code temperature=0} 是为了同一批数据重算得到同一结论（与 MET 的
     * {@code calculatorVersion} 同一诉求：结论要可复现）。
     */
    private String buildPayload(LlmRequest request) {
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

    private ExtractResult unavailable(String reason) {
        String tagged = reason + " | traceId=" + TraceContext.current();
        log.info("模型调用降级：{}", tagged);
        return ExtractResult.unavailable(tagged);
    }

    private static LlmTransport defaultTransport(LlmProperties properties) {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(1, properties.getTimeoutMs())))
                .build();
        return (json, timeoutMs) -> {
            HttpRequest request = HttpRequest.newBuilder(URI.create(properties.getBaseUrl()))
                    .timeout(Duration.ofMillis(Math.max(1, timeoutMs)))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new LlmTransport.LlmHttpResponse(response.statusCode(), response.body());
        };
    }
}
