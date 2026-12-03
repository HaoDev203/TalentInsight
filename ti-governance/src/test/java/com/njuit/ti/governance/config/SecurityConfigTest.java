package com.njuit.ti.governance.config;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.security.AuthContextHolder;
import com.njuit.ti.common.security.AuthHeaders;
import com.njuit.ti.common.security.PublicPaths;
import com.njuit.ti.common.security.ServiceSecurityInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;

import java.lang.reflect.Method;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 5.2.1 / 5.2.2 精简验证（本服务装配）。
 *
 * <p>只答三个问题：① 本服务 {@link SecurityConfig} 确实注册了服务侧闸门；
 * ② 白名单外缺身份头 → 401；③ 白名单与网关 {@link PublicPaths} 同源。
 * 闸门本身的四条行为判据在 ti-common 的 {@code ServiceSecurityInterceptorTest} 集中验证，
 * 六个服务不重复铺矩阵（用户要求「减少测试量但每个小点功能没问题」）。
 *
 * <p>用 standalone MockMvc 而非 {@code @SpringBootTest}：本服务 Controller 测试全是
 * {@code @ActiveProfiles("test")}，而 {@code SecurityConfig} 带 {@code @Profile("!test")}，
 * 起完整上下文反而测不到拦截器。standalone 直接装配，快且不碰真库。
 */
@DisplayName("5.2.1/5.2.2 服务侧安全配置")
class SecurityConfigTest {

    @RestController
    static class Probe {
        @GetMapping("/probe")
        public String probe() {
            return "ok";
        }
    }

    @AfterEach
    void clean() {
        AuthContextHolder.clear();
    }

    @SuppressWarnings("unchecked")
    private static List<HandlerInterceptor> interceptorsOf(SecurityConfig config) throws Exception {
        InterceptorRegistry registry = new InterceptorRegistry();
        config.addInterceptors(registry);
        // getInterceptors() 是 protected，反射取出即可（不依赖 Spring 版本公开 API）
        Method method = InterceptorRegistry.class.getDeclaredMethod("getInterceptors");
        method.setAccessible(true);
        return (List<HandlerInterceptor>) method.invoke(registry);
    }

    @Test
    @DisplayName("注册了服务侧闸门；缺身份头 401、带齐放行；白名单与网关同源")
    void registersGuardAndEnforces401() throws Exception {
        List<HandlerInterceptor> interceptors = interceptorsOf(new SecurityConfig());
        assertThat(interceptors).hasSizeGreaterThanOrEqualTo(1);
        assertThat(interceptors).anyMatch(i -> i instanceof ServiceSecurityInterceptor
                || i.getClass().getName().contains("MappedInterceptor"));

        MockMvc mvc = MockMvcBuilders.standaloneSetup(new Probe())
                .addInterceptors(interceptors.toArray(HandlerInterceptor[]::new))
                .build();

        mvc.perform(get("/probe")).andExpect(status().isUnauthorized());
        mvc.perform(get("/probe")
                        .header(AuthHeaders.USER_ID, "1")
                        .header(AuthHeaders.ROLES, "DATA_ANALYST")
                        .header(AuthHeaders.DATA_SCOPE, DataScope.ALL.name()))
                .andExpect(status().isOk());
        // 白名单路径没有对应 handler，放行后是 404，而不是被闸门拦成 401
        mvc.perform(get(PublicPaths.HEALTH_PATH)).andExpect(status().isNotFound());
        assertThat(PublicPaths.PUBLIC_PATHS)
                .containsExactly(PublicPaths.LOGIN_PATH, PublicPaths.HEALTH_PATH);
    }
}
