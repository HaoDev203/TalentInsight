package com.njuit.ti.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 服务侧安全闸门（tasks 5.2.1 / 5.2.2；plan 7.1「gateway 校验 token、服务内校验权限点与数据范围」）。
 *
 * <p>三条判据逐条对应：
 * <ol>
 *   <li><b>白名单外缺身份头 → 401</b>。用裸 HTTP 401、不包业务码：plan 6.1 的六个码里没有
 *       「未认证」，网关验签失败同样是裸 401，两侧保持同形。</li>
 *   <li><b>服务内不重复验签</b>：只解析网关注入的 {@code X-User-*} 头
 *       （{@link AuthContext#fromHeaders}），不读 {@code Authorization}、不触碰 {@code JwtUtils}。</li>
 *   <li><b>校验数据范围</b>：解析成功后放入 {@link AuthContextHolder}，供
 *       {@code DataScopeInterceptor} / {@code FieldMaskAdvice} 使用（服务端强制）。</li>
 * </ol>
 *
 * <p><b>为什么不是 {@code spring-boot-starter-security} 的过滤器链</b>：完整 starter 会让所有接口
 * 默认 401，连登录接口本身也锁在门外（{@code ti-system/pom.xml} 已注明）；而本项目的网关是
 * <b>唯一验签边界</b>（plan 7.1），服务侧只需确认「请求确实经过网关、身份可解析」，
 * 不需要再验一次签。偏差登记见 tasks 5.2 落地记录。
 *
 * <p>本类由六个服务各自的 {@code SecurityConfig} 注册，且配置类带 {@code @Profile("!test")}：
 * Phase 4 的 Controller 测试用 test profile 直连 MockMvc、多数请求不带身份头，
 * 不隔离会全部 401。
 */
public final class ServiceSecurityInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String path = request.getRequestURI();
        if (PublicPaths.PUBLIC_PATHS.contains(path) || PublicPaths.INTERNAL_PATHS.contains(path)) {
            AuthContextHolder.clear();
            return true;
        }

        String userId = request.getHeader(AuthHeaders.USER_ID);
        String roles = request.getHeader(AuthHeaders.ROLES);
        String scope = request.getHeader(AuthHeaders.DATA_SCOPE);
        if (isBlank(userId) || isBlank(roles) || isBlank(scope)) {
            AuthContextHolder.clear();
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return false;
        }

        // 头齐全但取值不可识别时由 fromHeaders 抛 40301，不降级为匿名上下文。
        AuthContextHolder.set(AuthContext.fromHeaders(userId, roles, scope));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        AuthContextHolder.clear();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
