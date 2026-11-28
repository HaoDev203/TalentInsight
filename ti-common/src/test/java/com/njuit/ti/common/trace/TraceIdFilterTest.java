package com.njuit.ti.common.trace;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 1.2.7：入站 traceId 透传、缺失生成、写 MDC 与响应头（plan 3.3 R4、8.2）。
 *
 * <p>三条容易漏掉的边界也在这里卡住：
 * <ol>
 *   <li>外部传进来的值不能无条件信任（换行符可伪造日志行）；</li>
 *   <li>下游抛异常时 MDC 仍要清理，否则线程池复用时 traceId 会串到下个请求；</li>
 *   <li>响应头与 MDC 必须是同一个值，否则响应体里的 traceId 查不到对应日志。</li>
 * </ol>
 */
@DisplayName("1.2.7 追踪过滤器")
class TraceIdFilterTest {

    private final TraceIdFilter filter = new TraceIdFilter();

    @Test
    @DisplayName("入站带合法 traceId → 原样透传到 MDC 与响应头，请求结束后清理")
    void propagatesAcceptableIncomingTraceId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/ping");
        request.addHeader(TraceContext.HEADER, "abc12345");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> inChain = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> inChain.set(TraceContext.current()));

        assertThat(inChain.get()).isEqualTo("abc12345");
        assertThat(response.getHeader(TraceContext.HEADER)).isEqualTo("abc12345");
        assertThat(TraceContext.current()).as("请求结束后 MDC 必须清空").isNull();
    }

    @Test
    @DisplayName("入站无 traceId → 生成 32 位十六进制，并在响应头回传")
    void generatesWhenAbsent() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> inChain = new AtomicReference<>();

        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/ping"), response,
                (req, res) -> inChain.set(TraceContext.current()));

        assertThat(inChain.get()).matches("[0-9a-f]{32}");
        assertThat(response.getHeader(TraceContext.HEADER)).isEqualTo(inChain.get());
    }

    @Test
    @DisplayName("入站 traceId 不合规（过短/含换行）→ 丢弃并重新生成，不透传脏值")
    void rejectsIllegalIncomingTraceId() throws Exception {
        MockHttpServletResponse shortOne = new MockHttpServletResponse();
        MockHttpServletRequest withShort = new MockHttpServletRequest("GET", "/x");
        withShort.addHeader(TraceContext.HEADER, "short");
        filter.doFilter(withShort, shortOne, (req, res) -> { });

        assertThat(shortOne.getHeader(TraceContext.HEADER)).matches("[0-9a-f]{32}");

        MockHttpServletRequest withNewline = new MockHttpServletRequest("GET", "/x");
        withNewline.addHeader(TraceContext.HEADER, "abcdefgh\n2026-01-01 INFO 伪造成日志行");
        MockHttpServletResponse injected = new MockHttpServletResponse();
        filter.doFilter(withNewline, injected, (req, res) -> { });

        assertThat(injected.getHeader(TraceContext.HEADER))
                .doesNotContain("\n")
                .matches("[0-9a-f]{32}");
    }

    @Test
    @DisplayName("下游抛异常时仍清理 MDC —— 否则线程池复用会把 traceId 串到下个请求")
    void clearsMdcWhenDownstreamThrows() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/boom");
        request.addHeader(TraceContext.HEADER, "abc12345");

        assertThatThrownBy(() -> filter.doFilter(request, new MockHttpServletResponse(),
                (req, res) -> {
                    throw new IllegalStateException("下游故障");
                }))
                .isInstanceOf(IllegalStateException.class);

        assertThat(TraceContext.current()).isNull();
    }
}
