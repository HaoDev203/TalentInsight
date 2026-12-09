package com.njuit.ti.common.config;

import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmConfigSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * LLM 自动装配的 classpath 边界（真机 2026-12-09 启动失败复盘）。
 *
 * <p>网关是 WebFlux、没有 spring-jdbc，但 {@link LlmAutoConfiguration} 注册在
 * {@code AutoConfiguration.imports} 里，所有依赖 ti-common 的服务都会加载它；
 * 其 {@code llmConfigSource} 方法签名带 {@code ObjectProvider<JdbcTemplate>}，
 * Spring 反射解析方法参数泛型时仍要加载 {@code JdbcTemplate}，真机因此抛
 * {@code TypeNotPresentException} → 网关 {@code Application run failed}。
 * 这里用 {@link FilteredClassLoader} 复现「没有 spring-jdbc 的服务」，把这条边界钉成可执行规范。
 */
@DisplayName("LLM 自动装配的 classpath 边界")
class LlmAutoConfigurationTest {

    private static final String JDBC_TEMPLATE = "org.springframework.jdbc.core.JdbcTemplate";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(LlmAutoConfiguration.class));

    @Test
    @DisplayName("有 spring-jdbc 的业务服务：照常装配配置源与模型客户端")
    void registersBeansWhenJdbcPresent() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(LlmConfigSource.class);
            assertThat(context).hasSingleBean(LlmClient.class);
        });
    }

    @Test
    @DisplayName("无 spring-jdbc 的服务（网关）：整段自动配置跳过，上下文仍能启动")
    void skipsWhenJdbcAbsent() {
        runner.withClassLoader(new FilteredClassLoader(JDBC_TEMPLATE))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(LlmConfigSource.class);
                    assertThat(context).doesNotHaveBean(LlmClient.class);
                });
    }
}
