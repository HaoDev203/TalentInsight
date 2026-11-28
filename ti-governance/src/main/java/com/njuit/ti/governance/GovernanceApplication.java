package com.njuit.ti.governance;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

// 不放宽 scanBasePackages：ti-common 的公共件（异常映射、Jackson 定制、traceId 过滤器）
// 由自动配置注册（META-INF/spring/...AutoConfiguration.imports）。
// 宽扫描会把 common 中依赖 optional 组件的配置类（如 MybatisPlusConfig）一并拖入，
// 未引该依赖的服务启动即 NoClassDefFoundError——已实测，见 tasks P-13。
@SpringBootApplication
public class GovernanceApplication {

    public static void main(String[] args) {
        SpringApplication.run(GovernanceApplication.class, args);
    }
}