package com.njuit.ti.governance.config;

import com.njuit.ti.common.security.PublicPaths;
import com.njuit.ti.common.security.ServiceSecurityInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 治理域服务侧安全闸门（tasks 5.2.2；plan 7.1）。
 *
 * <p><b>只注册一个拦截器</b>：{@link ServiceSecurityInterceptor} 负责「白名单外缺身份头 → 401」
 * 与「把 {@code AuthContext} 放进 {@code AuthContextHolder} 供数据范围/字段裁剪使用」，
 * <b>不重复验签</b>——验签是网关的职责，服务侧只确认请求确实经过网关。
 *
 * <p><b>白名单不在这里写死</b>：全部取 {@link PublicPaths}，与 {@code JwtGatewayFilter}
 * 4.1.3 同源；两处各写一份迟早会漂移到「网关放行、服务拒绝」。
 *
 * <p><b>{@code @Profile("!test")} 是回归隔离</b>，不是可选项：Phase 4 的 Controller 测试
 * 用 test profile 直连 {@code MockMvc}，多数请求不带身份头却断言 200/400/404。
 * 若不隔离，21 个已验收用例会全部 401。生产（default profile）真实生效，
 * 与 {@code SystemConfig} / {@code AnalysisConfig} 的隔离方式一致。
 */
@Profile("!test")
@Configuration
public class SecurityConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new ServiceSecurityInterceptor())
                .addPathPatterns("/**")
                .excludePathPatterns(PublicPaths.PUBLIC_PATHS.toArray(String[]::new))
                .excludePathPatterns(PublicPaths.INTERNAL_PATHS.toArray(String[]::new));
    }
}
