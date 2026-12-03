package com.njuit.ti.system.config;

import com.njuit.ti.system.application.ReviewService;
import com.njuit.ti.system.domain.FunctionPermissionMatrix;
import com.njuit.ti.system.domain.SeparationOfDutyValidator;
import com.njuit.ti.system.infra.DataScopeInterceptor;
import com.njuit.ti.system.infra.ReviewRequiredInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 系统域生产装配（tasks 5.1.6、P-61 的收口）。
 *
 * <p><b>为什么这三个 bean 要在这里显式声明</b>：它们都是「值对象/规则表」性质的类，
 * 没有外部依赖（无数据库、无 HTTP），在测试里直接 {@code new} 就够了，
 * 因此当初没加 {@code @Component}。但生产容器只认注解或 {@code @Bean}——
 * Phase 4 的 Controller 一旦注入应用服务，缺这三个 bean 就是启动即失败。
 *
 * <p>选 {@code @Configuration + @Bean} 而不是回填 {@code @Component}：
 * 「谁负责把纯领域类放进容器」是一个容器层面的事，写在配置类里，领域包里就不会出现
 * 框架注解，ArchUnit 的「域层不依赖框架」也继续成立。
 */
@Profile("!test")
@Configuration
public class SystemConfig {

    /**
     * 数据范围拦截器（5.2.4）：注册为 MyBatis 插件 bean，由 MyBatis-Plus 自动装配进
     * {@code MybatisPlusInterceptor} 链。{@code @Profile("!test")} 与整个配置类一致，
     * 测试上下文不加载、不碰真库。
     */
    @Bean
    public DataScopeInterceptor dataScopeInterceptor() {
        return new DataScopeInterceptor();
    }

    /**
     * 复核闸门（5.2.6）：作为 MVC 拦截器注册，只对标注 {@code @RequireReview} 的方法生效。
     * 与 {@link SecurityConfig} 的 {@code ServiceSecurityInterceptor} 并列，顺序上安全闸门先跑
     * （先确认身份，再判复核状态）。
     */
    @Bean
    public WebMvcConfigurer reviewInterceptorConfigurer(ReviewService reviewService) {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new ReviewRequiredInterceptor(reviewService));
            }
        };
    }

    /** 三员分立校验器（BI-07）：纯规则表，无状态。 */
    @Bean
    public SeparationOfDutyValidator separationOfDutyValidator() {
        return new SeparationOfDutyValidator();
    }

    /** 功能权限矩阵（spec 4.4）：六个角色 × 权限点的静态表，无状态。 */
    @Bean
    public FunctionPermissionMatrix functionPermissionMatrix() {
        return new FunctionPermissionMatrix();
    }
}
