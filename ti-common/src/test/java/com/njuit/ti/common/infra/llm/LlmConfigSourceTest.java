package com.njuit.ti.common.infra.llm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 5.5.7：配置源语义与「换配置必须清零熔断」（D-42）。
 *
 * <p>这两条如果只靠肉眼检查，最容易漏的是第二条——熔断状态在客户端实例上，
 * 换配置只改字段不会动它，于是「刚配好就熔断」会被当成配置错误排查半天。
 */
@DisplayName("5.5.7 配置源与热加载（D-42）")
class LlmConfigSourceTest {

    private static final LlmRequest REQUEST = LlmRequest.of("T-06@v1", "提示词正文", "{}");

    private static LlmProperties configured(String model) {
        LlmProperties p = new LlmProperties();
        p.setBaseUrl("http://llm.local/v1/chat/completions");
        p.setModel(model);
        p.setTimeoutMs(100);
        p.setMaxRetries(1);
        p.setCircuitThreshold(2);   // 连失败两次即熔断，便于一例内触发
        p.setCircuitCooldownMs(60_000);
        return p;
    }

    @Test
    @DisplayName("默认静态源原样返回注入的配置——其余五个服务行为不变的证据")
    void staticSourceReturnsSameInstance() {
        LlmProperties properties = configured("test-model");
        LlmConfigSource source = new StaticLlmConfigSource(properties);

        assertThat(source.current()).isSameAs(properties);
    }

    @Test
    @DisplayName("换模型后熔断计数清零：旧模型的连续失败不记到新配置头上")
    void configChangeResetsCircuit() {
        AtomicReference<LlmProperties> current = new AtomicReference<>(configured("model-a"));
        LlmConfigSource source = current::get;
        int[] calls = {0};

        HttpLlmClient client = new HttpLlmClient(source, (json, ms) -> {
            calls[0]++;
            return new LlmTransport.LlmHttpResponse(500, "");
        }, LlmUsageSink.NOOP);

        client.call(REQUEST);
        client.call(REQUEST);
        // 此时已熔断：第三次不发请求
        int beforeSwitch = calls[0];
        String degraded = client.call(REQUEST).reason();
        assertThat(degraded).contains("circuit-open");
        assertThat(calls[0]).isEqualTo(beforeSwitch);

        // 换模型（配置指纹变化）后再调一次：应当重新发出请求，而不是继续短路。
        // 断言「增加了」而非「+1」——maxRetries=1 时一次 call 会发两次 HTTP，
        // 精确次数会把断言钉在重试次数上，将来调参就误红
        current.set(configured("model-b"));
        client.call(REQUEST);
        assertThat(calls[0]).isGreaterThan(beforeSwitch);
    }

    @Test
    @DisplayName("总开关关闭：不发请求、不上报用量（不是一次调用尝试）")
    void disabledSendsNothing() {
        LlmProperties p = configured("test-model");
        p.setEnabled(false);
        int[] calls = {0};
        int[] reported = {0};

        HttpLlmClient client = new HttpLlmClient(
                new StaticLlmConfigSource(p),
                (json, ms) -> {
                    calls[0]++;
                    return new LlmTransport.LlmHttpResponse(200, "{\"choices\":[]}");
                },
                record -> reported[0]++);

        ExtractResult result = client.call(REQUEST);

        assertThat(result.isUnavailable()).isTrue();
        assertThat(result.reason()).contains("已停用");
        assertThat(calls[0]).isZero();
        assertThat(reported[0]).isZero();
    }
}
