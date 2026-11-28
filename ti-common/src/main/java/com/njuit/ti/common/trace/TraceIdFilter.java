package com.njuit.ti.common.trace;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 入站追踪过滤器（tasks 1.2.7、plan 3.3 R4、8.2）。
 *
 * <p>职责只有三件：取/生成 traceId、写 MDC、回写响应头。
 *
 * <p><b>为什么先写响应头再放行：</b>下游即使抛异常（含 {@code 50000} 兜底路径），
 * 响应头里也应带 traceId——用户报障时能拿到的唯一线索就是它。放在 {@code finally} 里
 * 会因为容器已提交响应而写不进去。
 *
 * <p><b>为什么 {@code finally} 一定要清 MDC：</b>Tomcat 线程是复用的，
 * 不清就会让上一个请求的 traceId 跟到下一个请求的日志里，排查时把人往错方向带。
 */
public class TraceIdFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String incoming = request.getHeader(TraceContext.HEADER);
        String traceId = TraceContext.isAcceptable(incoming) ? incoming : TraceContext.newTraceId();

        TraceContext.put(traceId);
        response.setHeader(TraceContext.HEADER, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            TraceContext.clear();
        }
    }
}
