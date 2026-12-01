package com.njuit.ti.common.config;

import com.njuit.ti.common.security.AuthContextArgumentResolver;
import com.njuit.ti.common.security.JwtProperties;
import com.njuit.ti.common.security.JwtUtils;
import com.njuit.ti.common.trace.TraceIdFilter;
import com.njuit.ti.common.web.GlobalExceptionHandler;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * {@code ti-common} 的自动装配入口。
 *
 * <p><b>为什么需要它：</b>业务模块的 {@code @SpringBootApplication} 只扫描 {@code com.njuit.ti.<模块>}，
 * 扫不到 {@code com.njuit.ti.common}。不在这里注册，{@code TraceIdFilter} 等公共件就只是「编进 jar 的死代码」，
 * 任务判据在测试里绿、在真实服务上不生效。
 *
 * <p><b>为什么不在这里注册 MyBatis-Plus（实测踩过）：</b>{@code @ConditionalOnClass}
 * 若写成类字面量（{@code SomeClass.class}），注解值本身就要解析该类型——条件尚未求值，
 * 类加载已发生。{@code ti-common} 对 MyBatis-Plus 是 optional 依赖，不向下传递，
 * 于是没有该依赖的服务（如 {@code ti-system}、网关）会在加载本类时直接
 * {@code NoClassDefFoundError}，连启动都进不去。故 {@link MybatisPlusConfig} 改由
 * <b>需要数据库的业务模块显式 {@code @Import}</b>（Phase 2 的 4.1.x 落地），
 * 谁引依赖谁启用，边界不留模糊地带。
 *
 * <p><b>两条条件边界：</b>
 * <ol>
 *   <li>{@code TraceIdFilter} 只在 <b>Servlet</b> 应用注册——网关是 WebFlux（REACTIVE），
 *       Servlet Filter 进不去，且其父类需要 {@code jakarta.servlet}，网关没有；</li>
 *   <li>{@code JwtUtils} 只在配置了 {@code ti.jwt.secret} 时注册——Phase 1 的服务还没配密钥，
 *       强制注册会让 1.1.10 的「七服务可启动」当场失效。</li>
 * </ol>
 */
@AutoConfiguration
@EnableConfigurationProperties(JwtProperties.class)
@Import(JacksonConfig.class)
public class TiCommonAutoConfiguration {

    /**
     * 未配 {@code ti.jwt.secret} 时不注册——Phase 1 的七个服务还没配密钥，
     * 强制注册会让 1.1.10 的「七服务可启动」当场失效。配置一旦出现，说明鉴权链路已接通。
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "ti.jwt", name = "secret")
    public JwtUtils jwtUtils(JwtProperties properties) {
        return new JwtUtils(properties);
    }

    /** 只有 Servlet 应用（六个业务服务）才注册追踪过滤器与统一异常映射；网关走不到这里。 */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnClass(name = "jakarta.servlet.Filter")
    @Import(GlobalExceptionHandler.class)
    static class ServletSection {

        /**
         * 最高优先级：traceId 必须在日志、鉴权、业务逻辑之前进入 MDC，
         * 否则最早那几条日志会缺 traceId，排查时正好断在起点。
         */
        @Bean
        @Order(Ordered.HIGHEST_PRECEDENCE)
        @ConditionalOnMissingBean
        public TraceIdFilter traceIdFilter() {
            return new TraceIdFilter();
        }

        /**
         * 把身份头解析成 {@code AuthContext} 方法参数（tasks 4.2~4.7 的前置补件，P-57）。
         *
         * <p>只加一个参数解析器，不动消息转换器与视图解析——Phase 4 的 Controller 全部是
         * {@code @RestController}，多配一层只会制造「到底哪层改了行为」的疑问。
         */
        @Bean
        @ConditionalOnMissingBean(name = "tiAuthContextWebMvcConfigurer")
        public WebMvcConfigurer tiAuthContextWebMvcConfigurer() {
            return new WebMvcConfigurer() {
                @Override
                public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
                    resolvers.add(new AuthContextArgumentResolver());
                }
            };
        }
    }
}
