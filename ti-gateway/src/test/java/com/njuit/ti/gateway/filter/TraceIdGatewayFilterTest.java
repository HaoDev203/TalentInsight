package com.njuit.ti.gateway.filter;

import com.njuit.ti.common.trace.TraceContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 1.4.4 网关追踪标识与访问日志。
 *
 * <p>验四件事：入站无头时生成并注入下游、入站合规头时原样透传、入站非法头时丢弃重建
 * （防日志注入）、请求结束后 MDC 不残留（防线程复用串号）。
 */
@DisplayName("1.4.4 网关 traceId 过滤器")
class TraceIdGatewayFilterTest {

    private final TraceIdGatewayFilter filter = new TraceIdGatewayFilter();

    /** 记录下游收到的 traceId，返回空 Mono 模拟「已转发」。 */
    private static GatewayFilterChain capturingChain(AtomicReference<String> sink) {
        return exchange -> {
            sink.set(exchange.getRequest().getHeaders().getFirst(TraceContext.HEADER));
            exchange.getResponse().setStatusCode(HttpStatus.OK);
            return Mono.empty();
        };
    }

    @Test
    @DisplayName("入站无 X-Trace-Id 时生成 32 位并注入下游，响应头同值")
    void generatesWhenAbsent() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/system/ping").build());
        AtomicReference<String> forwarded = new AtomicReference<>();

        filter.filter(exchange, capturingChain(forwarded)).block();

        String traceId = forwarded.get();
        assertThat(traceId).isNotBlank().hasSize(32);
        assertThat(exchange.getResponse().getHeaders().getFirst(TraceContext.HEADER)).isEqualTo(traceId);
    }

    @Test
    @DisplayName("入站合规 X-Trace-Id 原样透传")
    void passesThroughAcceptable() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/system/ping")
                        .header(TraceContext.HEADER, "client-provided-0001")
                        .build());
        AtomicReference<String> forwarded = new AtomicReference<>();

        filter.filter(exchange, capturingChain(forwarded)).block();

        assertThat(forwarded.get()).isEqualTo("client-provided-0001");
        assertThat(exchange.getResponse().getHeaders().getFirst(TraceContext.HEADER))
                .isEqualTo("client-provided-0001");
    }

    @Test
    @DisplayName("入站非法 X-Trace-Id（过短/含换行）被丢弃并重新生成")
    void rejectsIllegal() {
        for (String illegal : new String[]{"short", "inject\nfake-log-line"}) {
            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.get("/api/v1/system/ping")
                            .header(TraceContext.HEADER, illegal)
                            .build());
            AtomicReference<String> forwarded = new AtomicReference<>();

            filter.filter(exchange, capturingChain(forwarded)).block();

            assertThat(forwarded.get())
                    .as("非法值 %s 必须被替换", illegal)
                    .isNotEqualTo(illegal)
                    .hasSize(32);
        }
    }

    @Test
    @DisplayName("请求结束后 MDC 不残留 traceId")
    void clearsMdc() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/system/ping").build());

        filter.filter(exchange, capturingChain(new AtomicReference<>())).block();

        assertThat(TraceContext.current()).isNull();
    }

    @Test
    @DisplayName("过滤器顺序为最高优先级：早于任何可能提前返回的过滤器")
    void runsFirst() {
        assertThat(filter.getOrder()).isEqualTo(Integer.MIN_VALUE);
    }
}
