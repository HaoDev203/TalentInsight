package com.njuit.ti.common.security;

import java.util.List;

/**
 * 全站白名单与内部端点路径的<b>单一事实来源</b>（tasks 5.2.2、4.1.3）。
 *
 * <p>网关（{@code JwtGatewayFilter}）与六个业务服务的 {@code SecurityConfig} 共用本类。
 * 白名单若两处各写一份，改一处漏另一处就是「网关放行、服务拒绝」或反之，且两边都不报错，
 * 只能靠真实链路抓包才发现——{@code JwtGatewayFilter} 的类注释早已预留了 5.2.2 的下沉指向。
 *
 * <p>刻意用 {@code equals} 精确匹配而非 {@code startsWith}：前缀匹配会把
 * {@code /api/v1/system/auth/login/../users} 一类路径一并放进白名单，形成隐式扩权。
 */
public final class PublicPaths {

    /** 登录：唯一不需要令牌的业务入口。 */
    public static final String LOGIN_PATH = "/api/v1/system/auth/login";

    /** 健康检查：网关自身的 actuator 端点。 */
    public static final String HEALTH_PATH = "/actuator/health";

    /** 白名单（4.1.3 判据：恰好两条）。 */
    public static final List<String> PUBLIC_PATHS = List.of(LOGIN_PATH, HEALTH_PATH);

    /**
     * 内部端点：网关直接短路、不转发下游（plan 6.2 的 E-02 第 3 点）。
     * 服务侧同样列入放行，由 {@code ServiceTokenGuard} 兜第二道，不放用户身份头。
     */
    public static final List<String> INTERNAL_PATHS = List.of(
            "/api/v1/collection/posts/skill-extract-status",
            "/api/v1/collection/posts:ingest");

    private PublicPaths() {
    }
}
