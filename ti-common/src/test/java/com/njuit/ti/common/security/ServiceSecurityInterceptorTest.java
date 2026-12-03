package com.njuit.ti.common.security;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 5.2.1 / 5.2.2 精简验证：白名单、无身份头 401、数据范围入上下文、不二次验签。
 *
 * <p>纯 Servlet mock，不启 Spring 上下文、不连库、不引 spring-security——这是用户要求的
 * 「测试精简但每个小点功能没问题」：判据四条各一例，不做 6×N 的重复矩阵。
 */
@DisplayName("5.2.1/5.2.2 服务侧安全闸门")
class ServiceSecurityInterceptorTest {

    private final ServiceSecurityInterceptor interceptor = new ServiceSecurityInterceptor();

    @AfterEach
    void clean() {
        AuthContextHolder.clear();
    }

    @Test
    @DisplayName("登录与健康检查在白名单内，无需身份头即可放行")
    void publicPathsPassWithoutHeaders() {
        for (String path : PublicPaths.PUBLIC_PATHS) {
            MockHttpServletRequest req = new MockHttpServletRequest("GET", path);
            MockHttpServletResponse resp = new MockHttpServletResponse();
            assertThat(interceptor.preHandle(req, resp, new Object())).isTrue();
            assertThat(resp.getStatus()).isEqualTo(200);
        }
    }

    @Test
    @DisplayName("白名单外缺身份头 → 401（裸状态，不带业务码，与网关同形）")
    void missingHeadersRejectedWith401() {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/system/users");
        MockHttpServletResponse resp = new MockHttpServletResponse();
        assertThat(interceptor.preHandle(req, resp, new Object())).isFalse();
        assertThat(resp.getStatus()).isEqualTo(401);
        assertThat(AuthContextHolder.get()).isNull();
    }

    @Test
    @DisplayName("身份头齐全 → 解析出数据范围入 AuthContextHolder，且全程不读 Authorization（不二次验签）")
    void headersResolveIntoContextWithoutJwtVerification() {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/system/users");
        req.addHeader(AuthHeaders.USER_ID, "7");
        req.addHeader(AuthHeaders.ROLES, "TEACHER");
        req.addHeader(AuthHeaders.DATA_SCOPE, DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE.name());
        req.addHeader("Authorization", "Bearer should-not-be-touched");
        MockHttpServletResponse resp = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(req, resp, new Object())).isTrue();
        AuthContext context = AuthContextHolder.get();
        assertThat(context).isNotNull();
        assertThat(context.userId()).isEqualTo(7L);
        assertThat(context.roles()).containsExactly(RoleCode.TEACHER);
        assertThat(context.dataScope()).isEqualTo(DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE);

        interceptor.afterCompletion(req, resp, new Object(), null);
        assertThat(AuthContextHolder.get()).isNull();
    }

    @Test
    @DisplayName("内部端点放行，由 ServiceTokenGuard 兜第二道")
    void internalPathsPass() {
        for (String path : PublicPaths.INTERNAL_PATHS) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", path);
            MockHttpServletResponse resp = new MockHttpServletResponse();
            assertThat(interceptor.preHandle(req, resp, new Object())).isTrue();
        }
    }
}
