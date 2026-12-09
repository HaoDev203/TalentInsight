package com.njuit.ti.common.infra.llm;

import com.njuit.ti.common.config.LlmAutoConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 5.5.1 / 5.5.2 / 5.5.3 / 5.5.6 精简验证：三类故障各一例、成功一例、熔断一例、profile 隔离一例，
 * 外加**调用契约**（提示词正文是否真的进了报文、缺正文/缺模型是否显式降级）。
 *
 * <p>用注入的假 {@link LlmTransport} 模拟故障，不真发网络请求（用户要求测试精简）。
 */
@DisplayName("5.5 大模型客户端与降级（BI-09 · TR-03）")
class LlmClientTest {

    private static final String PROMPT = "你是岗位技能抽取器。只输出 JSON。";
    private static final LlmRequest REQUEST = LlmRequest.of("T-01@v1", PROMPT, "{\"jd\":\"...\"}");

    /** OpenAI 兼容响应：内容藏在 choices[0].message.content。 */
    private static final String OPENAI_BODY =
            "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"{\\\"items\\\":[1]}\"}}]}";

    private static LlmProperties configured() {
        LlmProperties p = new LlmProperties();
        p.setBaseUrl("http://llm.local/v1/chat/completions");
        p.setModel("test-model");
        p.setTimeoutMs(100);
        p.setMaxRetries(2);
        p.setCircuitThreshold(2);
        p.setCircuitCooldownMs(60_000);
        return p;
    }

    private static ExtractResult callWith(LlmProperties p, LlmTransport transport) {
        return new HttpLlmClient(p, transport).call(REQUEST);
    }

    @Test
    @DisplayName("报文是 OpenAI 兼容格式：model + system=提示词正文 + user=输入，temperature=0")
    void payloadCarriesPrompt() {
        AtomicReference<String> sent = new AtomicReference<>();
        callWith(configured(), (json, ms) -> {
            sent.set(json);
            return new LlmTransport.LlmHttpResponse(200, OPENAI_BODY);
        });

        String payload = sent.get();
        assertThat(payload).contains("\"model\":\"test-model\"");
        assertThat(payload).contains("\"role\":\"system\"").contains(PROMPT);
        assertThat(payload).contains("\"role\":\"user\"").contains("{\\\"jd\\\"");
        assertThat(payload).contains("\"temperature\":0");
        // 旧报文只剩模板号，模型收到也不知道要做什么——这里钉住它不再出现
        assertThat(payload).doesNotContain("templateId");
    }

    @Test
    @DisplayName("成功响应只取 choices[0].message.content，不把整包 JSON 交给业务层")
    void successExtractsContent() {
        ExtractResult result = callWith(configured(),
                (json, ms) -> new LlmTransport.LlmHttpResponse(200, OPENAI_BODY));
        assertThat(result.isUnavailable()).isFalse();
        assertThat(result.content()).isEqualTo("{\"items\":[1]}");
    }

    @Test
    @DisplayName("2xx 但结构不符：显式不可用，原因点名 choices[0]")
    void wrongShapeDegrades() {
        ExtractResult result = callWith(configured(),
                (json, ms) -> new LlmTransport.LlmHttpResponse(200, "{\"items\":[1]}"));
        assertThat(result.isUnavailable()).isTrue();
        assertThat(result.reason()).contains("choices[0]");
    }

    @Test
    @DisplayName("缺提示词正文：不发请求，直接显式降级（否则模型只能瞎猜）")
    void missingPromptDoesNotCallTransport() {
        int[] calls = {0};
        LlmRequest noPrompt = LlmRequest.of("T-02@v1", "", "{}");
        ExtractResult result = new HttpLlmClient(configured(), (json, ms) -> {
            calls[0]++;
            return new LlmTransport.LlmHttpResponse(200, OPENAI_BODY);
        }).call(noPrompt);

        assertThat(result.isUnavailable()).isTrue();
        assertThat(result.reason()).contains("提示词正文").contains("T-02@v1");
        assertThat(calls[0]).isZero();
    }

    @Test
    @DisplayName("缺模型名：不发请求，直接显式降级（OpenAI 兼容接口 model 必填）")
    void missingModelDegrades() {
        LlmProperties p = configured();
        p.setModel("");
        int[] calls = {0};
        ExtractResult result = new HttpLlmClient(p, (json, ms) -> {
            calls[0]++;
            return new LlmTransport.LlmHttpResponse(200, OPENAI_BODY);
        }).call(REQUEST);

        assertThat(result.isUnavailable()).isTrue();
        assertThat(result.reason()).contains("ti.llm.model");
        assertThat(calls[0]).isZero();
    }

    @Test
    @DisplayName("超时：返回 unavailable，不抛到业务层，原因带故障类型与 traceId")
    void timeoutDegrades() {
        ExtractResult result = callWith(configured(), (json, ms) -> {
            throw new HttpTimeoutException("read timed out");
        });
        assertThat(result.isUnavailable()).isTrue();
        assertThat(result.content()).isNull();
        assertThat(result.reason()).contains("HttpTimeoutException").contains("traceId=");
    }

    @Test
    @DisplayName("429 限流：重试后仍不可用，同一降级出口")
    void rateLimitDegrades() {
        ExtractResult result = callWith(configured(),
                (json, ms) -> new LlmTransport.LlmHttpResponse(429, ""));
        assertThat(result.isUnavailable()).isTrue();
        assertThat(result.reason()).contains("429");
    }

    @Test
    @DisplayName("5xx 服务故障：可用标记非空串、内容不冒充成功")
    void serverErrorDegrades() {
        ExtractResult result = callWith(configured(),
                (json, ms) -> new LlmTransport.LlmHttpResponse(503, ""));
        assertThat(result.isUnavailable()).isTrue();
        assertThat(result.reason()).contains("503");
    }

    @Test
    @DisplayName("IOException 也走同一出口")
    void ioFailureDegrades() {
        assertThat(callWith(configured(), (json, ms) -> {
            throw new IOException("connection reset");
        }).isUnavailable()).isTrue();
    }

    @Test
    @DisplayName("连续失败达阈值后熔断打开，后续调用不再打传输")
    void circuitBreakerOpens() {
        LlmProperties p = configured();
        int[] calls = {0};
        HttpLlmClient client = new HttpLlmClient(p, (json, ms) -> {
            calls[0]++;
            return new LlmTransport.LlmHttpResponse(500, "");
        });
        client.call(REQUEST);
        client.call(REQUEST);
        int before = calls[0];
        ExtractResult third = client.call(REQUEST);
        assertThat(third.isUnavailable()).isTrue();
        assertThat(third.reason()).contains("circuit-open");
        assertThat(calls[0]).isEqualTo(before); // 熔断短路，未再发请求
    }

    @Test
    @DisplayName("profile 隔离：fake-llm 才给固定结果；生产默认不是 Fake")
    void fakeOnlyInFakeProfile() {
        LlmProperties p = configured();
        LlmAutoConfiguration config = new LlmAutoConfiguration();

        // 生产实例存在即可；不配 base-url 的实例用于验证「未接通即显式降级」，避免真发网络请求
        LlmClient production = config.llmClient(new StaticLlmConfigSource(p), p,
                LlmUsageSink.NOOP, new MockEnvironment());
        assertThat(production).isInstanceOf(HttpLlmClient.class);
        LlmProperties unconfigured = new LlmProperties();
        assertThat(new HttpLlmClient(unconfigured).call(REQUEST).isUnavailable()).isTrue();

        MockEnvironment fakeEnv = new MockEnvironment();
        fakeEnv.setActiveProfiles("fake-llm");
        LlmClient fake = config.llmClient(new StaticLlmConfigSource(p), p,
                LlmUsageSink.NOOP, fakeEnv);
        assertThat(fake).isInstanceOf(FakeLlmClient.class);
        assertThat(fake.call(REQUEST).content()).isEqualTo("{\"items\":[]}");
    }
}
