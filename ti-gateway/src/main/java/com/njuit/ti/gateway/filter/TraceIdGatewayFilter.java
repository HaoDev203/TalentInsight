package com.njuit.ti.gateway.filter;

import com.njuit.ti.common.trace.TraceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 网关侧追踪标识与访问日志（tasks 1.4.4，依据 plan 3.3 R4、8.2）。
 *
 * <p><b>为什么网关要自己实现一份。</b>{@code ti-common} 里已有 {@code TraceIdFilter}，
 * 但它是 Servlet 的 {@code OncePerRequestFilter}，而网关是 WebFlux 栈——
 * ArchUnit 第 ⑥ 条明确禁止网关引用 {@code ti-common.web}（该子包挂 Servlet 类型，
 * 加载即冲突）。所以复用是「复用常量与工具，不复用实现」：
 * 键名与头名统一取自 {@link TraceContext}，避免两侧各写一份字面量而漂移。
 *
 * <p><b>三个必须做对的地方。</b>
 * <ol>
 *   <li><b>先校验再透传。</b>外部传入的 {@code X-Trace-Id} 用
 *       {@link TraceContext#isAcceptable} 校验（长度 8~64、只允许字母数字与 -_）。
 *       不校验的话，调用方能把换行符塞进来伪造整行日志（日志注入），
 *       而日志是本项目排障的唯一手段。</li>
 *   <li><b>转发前就写进请求头。</b>下游的 {@code TraceIdFilter} 是「有则沿用、无则生成」，
 *       网关不注入的话整条链会各自生成各自的 traceId，日志就串不起来——
 *       这正是本条任务要解决的问题。</li>
 *   <li><b>MDC 不能「设了就不管」。</b>WebFlux 下同一个请求可能在不同线程上被处理，
 *       把 MDC 设在 filter 线程上、指望后面的日志都带上，是不成立的。
 *       因此访问日志用 {@code put/clear} 只包住那一条 log，既不漏也不串号。</li>
 * </ol>
 *
 * <p><b>顺序。</b>取 {@link Ordered#HIGHEST_PRECEDENCE}：traceId 必须在任何其它网关过滤器
 * 之前就位，否则后续过滤器一旦提前返回（如鉴权 401），那条响应就没有 traceId。
 */
@Component
public class TraceIdGatewayFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(TraceIdGatewayFilter.class);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String traceId = resolveTraceId(exchange.getRequest());

        ServerHttpRequest request = exchange.getRequest().mutate()
                .headers(headers -> headers.set(TraceContext.HEADER, traceId))
                .build();
        ServerWebExchange mutated = exchange.mutate().request(request).build();

        // 响应头在链路开始前就写：出错时也要能让调用方拿到 traceId 去报障
        mutated.getResponse().getHeaders().set(TraceContext.HEADER, traceId);

        long startNanos = System.nanoTime();
        return chain.filter(mutated)
                .doFinally(signal -> logAccess(traceId, mutated, startNanos));
    }

    /**
     * 取入站 traceId，不合规就新建。
     *
     * <p>刻意不做「空串也当合法」的兼容：空值继续往下传等于让下游去猜。
     */
    private String resolveTraceId(ServerHttpRequest request) {
        String inbound = request.getHeaders().getFirst(TraceContext.HEADER);
        return TraceContext.isAcceptable(inbound) ? inbound : TraceContext.newTraceId();
    }

    private void logAccess(String traceId, ServerWebExchange exchange, long startNanos) {
        long costMs = (System.nanoTime() - startNanos) / 1_000_000;
        TraceContext.put(traceId);
        try {
            log.info("网关请求 method={} path={} status={} cost={}ms",
                    exchange.getRequest().getMethod(),
                    exchange.getRequest().getURI().getRawPath(),
                    exchange.getResponse().getStatusCode(),
                    costMs);
        } finally {
            TraceContext.clear();
        }
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
