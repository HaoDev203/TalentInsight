package com.njuit.ti.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

// 网关只扫描自己的包，不扫 com.njuit.ti.common：ti-common 已在 pom 中排除 spring-boot-starter-web，
// 其 web 子包依赖 Servlet，一旦被加载即与 WebFlux 冲突（tasks 1.1.3、1.1.12 ⑤）。
@SpringBootApplication
public class GatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
