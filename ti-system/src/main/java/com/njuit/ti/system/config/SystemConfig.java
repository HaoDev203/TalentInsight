package com.njuit.ti.system.config;

import com.njuit.ti.system.domain.FunctionPermissionMatrix;
import com.njuit.ti.system.domain.SeparationOfDutyValidator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.context.annotation.Profile;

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
     * 口令哈希：BCrypt，强度取默认 10。
     *
     * <p>不降强度（测试里用 4 是为了跑得快）：强度 10 单次约 60~80ms，
     * 登录是低频操作，省这几十毫秒没有意义，而强度每降一级，离线爆破成本就降一半。
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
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
