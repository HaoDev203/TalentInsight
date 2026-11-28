package com.njuit.ti.common.config;

import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.njuit.ti.common.security.JwtUtils;
import com.njuit.ti.common.trace.TraceIdFilter;
import com.njuit.ti.common.web.GlobalExceptionHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 自动装配的落地验证（tasks 1.2.7/1.2.8/1.2.9/1.2.11 的生效前提）。
 *
 * <p>没有这一层，上述四个类只是「编进 jar 但没人实例化」的死代码——单测全绿、真实服务上
 * traceId 不会出现在响应头、JWT 也拿不到。所以这里必须证明：装配确实发生，且三条条件边界成立。
 */
@DisplayName("ti-common 自动装配")
class TiCommonAutoConfigurationTest {

    private static final String SECRET = "ti-dev-only-secret-key-please-override-32";

    private final WebApplicationContextRunner servletRunner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TiCommonAutoConfiguration.class));

    @Test
    @DisplayName("Servlet 应用 + 已配密钥 → 过滤器、异常映射、JWT、Jackson 就位")
    void registersEverythingInServletApplication() {
        servletRunner.withPropertyValues("ti.jwt.secret=" + SECRET).run(context -> {
            assertThat(context).hasSingleBean(TraceIdFilter.class);
            assertThat(context).hasSingleBean(GlobalExceptionHandler.class);
            assertThat(context).hasSingleBean(JwtUtils.class);
            assertThat(context).hasSingleBean(JacksonConfig.class);
            assertThat(context).hasNotFailed();
        });
    }

    @Test
    @DisplayName("MyBatis-Plus 不自动注册：类字面量条件会在无该依赖的服务上炸（实测 NoClassDefFoundError）")
    void doesNotAutoRegisterMybatisPlus() {
        servletRunner.withPropertyValues("ti.jwt.secret=" + SECRET).run(context -> {
            assertThat(context).doesNotHaveBean(MybatisPlusInterceptor.class);
            assertThat(context).hasNotFailed();
        });
    }

    @Test
    @DisplayName("未配 ti.jwt.secret → 不注册 JwtUtils，但整段装配不失败（1.1.10 的服务仍能启动）")
    void skipsJwtWithoutSecretButStillStarts() {
        servletRunner.run(context -> {
            assertThat(context).doesNotHaveBean(JwtUtils.class);
            assertThat(context).hasSingleBean(TraceIdFilter.class);
            assertThat(context).hasNotFailed();
        });
    }

    @Test
    @DisplayName("非 Web 上下文 → 不注册 Servlet 过滤器（网关是 WebFlux，塞进去会启动失败）")
    void doesNotRegisterServletFilterOutsideWebApplication() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(TiCommonAutoConfiguration.class))
                .withPropertyValues("ti.jwt.secret=" + SECRET)
                .run(context -> {
                    assertThat(context).doesNotHaveBean(TraceIdFilter.class);
                    assertThat(context).hasSingleBean(JwtUtils.class);
                    assertThat(context).hasNotFailed();
                });
    }
}
