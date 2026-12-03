package com.njuit.ti.common.config;

import com.njuit.ti.common.infra.llm.FakeLlmClient;
import com.njuit.ti.common.infra.llm.HttpLlmClient;
import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmProperties;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * 模型客户端装配（tasks 5.5.2 / 5.5.3）。
 *
 * <p><b>单一出口、三种形态</b>：
 * <ul>
 *   <li>{@code fake-llm} profile → {@link FakeLlmClient}（离线固定结果）；</li>
 *   <li>其余 → {@link HttpLlmClient}：配了 {@code ti.llm.base-url} 才真发请求，
 *       未配置时由客户端自己显式降级为 unavailable，<b>不假装成功</b>；</li>
 *   <li>{@code @ConditionalOnMissingBean} → 测试上下文里的 Fake 替身优先，
 *       自动配置不插手，Phase 3/4 的用例不受影响。</li>
 * </ul>
 *
 * <p>两个业务 Config 的「永远不可用」占位 bean 已移除：可替换组件只在接口后换配置，
 * 不在每个服务各写一份（Phase 5 目标）。
 */
@AutoConfiguration
@EnableConfigurationProperties(LlmProperties.class)
public class LlmAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(LlmClient.class)
    public LlmClient llmClient(LlmProperties properties, Environment environment) {
        if (environment.acceptsProfiles(Profiles.of("fake-llm"))) {
            return new FakeLlmClient(properties.getFakeResponse());
        }
        return new HttpLlmClient(properties);
    }
}
