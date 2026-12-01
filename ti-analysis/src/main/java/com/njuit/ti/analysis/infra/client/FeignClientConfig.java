package com.njuit.ti.analysis.infra.client;

import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Configuration;

/**
 * Feign 客户端的注册点（S-06）。
 *
 * <p>放在 `infra/client/` 而不是启动类：架构门禁 ⑤ 要求对 `org.springframework.cloud.openfeign`
 * 的依赖只出现在出站适配层，启动类上的 `@EnableFeignClients` 会被同一条规则判违规。
 * 只扫本包，避免把别处误加的客户端注册进来。
 */
@Configuration
@EnableFeignClients(basePackages = "com.njuit.ti.analysis.infra.client")
public class FeignClientConfig {
}
