package com.njuit.ti.common.config;

import com.njuit.ti.common.crypto.AesGcmCipher;
import com.njuit.ti.common.infra.llm.DbLlmConfigSource;
import com.njuit.ti.common.infra.llm.FakeLlmClient;
import com.njuit.ti.common.infra.llm.HttpLlmClient;
import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmConfigSource;
import com.njuit.ti.common.infra.llm.LlmProperties;
import com.njuit.ti.common.infra.llm.LlmUsageSink;
import com.njuit.ti.common.infra.llm.StaticLlmConfigSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Duration;

/**
 * 模型客户端装配（tasks 5.5.2 / 5.5.3 / 5.5.8）。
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
 * <p><b>v3.0 的两个可插拔点</b>（D-42、D-43）：
 * <ul>
 *   <li>{@link LlmConfigSource}：默认 {@link StaticLlmConfigSource}，<b>行为与 v3.0 之前完全一致</b>。
 *       需要热加载的服务把 {@code ti.llm.config-source} 设为 {@code db}，即改用
 *       {@link DbLlmConfigSource} 读 {@code v_ai_config}；也可以自己提供一个实现，本自动配置自动让位；</li>
 *   <li>{@link LlmUsageSink}：默认空操作。持有调用记录表的服务提供实现即开始计量。</li>
 * </ul>
 * 两个点都用 {@code ObjectProvider} 取默认值，因此**没有提供实现的服务不需要多写一行**。
 *
 * <p><b>classpath 边界（2026-12-09 真机修复）</b>：本类注册在
 * {@code AutoConfiguration.imports}，会被网关（WebFlux、无 spring-jdbc）一并加载；
 * {@code llmConfigSource} 的参数泛型引用 {@code JdbcTemplate}，Spring 反射解析方法参数时
 * 仍要加载该类型，网关上便抛 {@code TypeNotPresentException} → 整个应用起不来。
 * 用 {@code name} 字符串而不是 {@code JdbcTemplate.class}：类字面量注解值在条件求值前
 * 就要解析类型，会在同一个 classpath 上直接 {@code NoClassDefFoundError}
 * （{@link TiCommonAutoConfiguration} 的 MyBatis-Plus 已踩过这个坑）。
 * 条件不成立时整段跳过；网关源码不注入任何 LLM bean，业务侧行为不变。
 */
@AutoConfiguration
@ConditionalOnClass(name = "org.springframework.jdbc.core.JdbcTemplate")
@EnableConfigurationProperties(LlmProperties.class)
public class LlmAutoConfiguration {

    /**
     * 配置源开关：{@code db} = 读库热加载，其余（含未配置）= 启动期绑定值。
     *
     * <p><b>为什么要有开关，而不是「有库就一律读库」</b>：{@code v_ai_config} 只授给
     * `ti_analysis` 与 `ti_collection` 两个账号（V9 / V10）。若让七个服务都去查，
     * 其余五个每次取配置都会得到一条 {@code SELECT command denied}——它们不调模型时
     * 虽然查不到（{@link LlmConfigSource#current()} 是懒调用），但一旦有人接上模型调用，
     * 看到的是「每 30 秒一条 WARN 且悄悄退回环境变量」，排查成本极高。
     * 开关把「谁能读这份配置」与「谁被授了权」钉在同一处。
     */
    static final String CONFIG_SOURCE_PROPERTY = "ti.llm.config-source";

    /**
     * 配置源：读库热加载（开关打开）或启动期绑定值（默认）。
     *
     * <p><b>{@code JdbcTemplate} 必须用 {@link ObjectProvider} 惰性取</b>，不能写成
     * {@code @ConditionalOnBean(JdbcTemplate.class)}——那条注解在<b>组件扫描期</b>求值，
     * 早于 {@code DataSourceAutoConfiguration} 注册 bean，因此恒为 false，
     * 表现是「单测全绿、真机整体失效」（P-89 的同一个坑）。惰性取 + 运行期判空，
     * 有库就查、没库就退化为环境变量，两种上下文都能启动。
     *
     * <p>返回类型写成接口 {@code LlmConfigSource} 而不是实现类：调用方按
     * {@code instanceof} 判「这一份支不支持热加载」即可，不必反向依赖实现类；
     * 而 {@code @ConditionalOnMissingBean} 也才能真正按接口让位给测试替身。
     */
    @Bean
    @ConditionalOnMissingBean(LlmConfigSource.class)
    public LlmConfigSource llmConfigSource(LlmProperties properties,
                                           Environment environment,
                                           ObjectProvider<JdbcTemplate> jdbcProvider,
                                           AesGcmCipher cipher) {
        if (!"db".equalsIgnoreCase(environment.getProperty(CONFIG_SOURCE_PROPERTY, "static"))) {
            return new StaticLlmConfigSource(properties);
        }
        return new DbLlmConfigSource(jdbcProvider.getIfAvailable(), properties, environment, cipher,
                Clock.systemDefaultZone(), Duration.ofSeconds(DbLlmConfigSource.TTL_SECONDS));
    }

    /**
     * 用量上报：默认空操作。
     *
     * <p>做成**默认 bean** 而不是 {@code ObjectProvider} 取默认值，是为了让
     * {@link #llmClient} 的参数保持简单类型——测试上下文里能直接传一个 NOOP，
     * 不必为了构造 {@code ObjectProvider} 写一堆匿名内部类。
     *
     * <p>持有 {@code ai_call_log} 的服务（目前只有 `ti-analysis`）提供自己的实现后，
     * 本默认 bean 因 {@code @ConditionalOnMissingBean} 自动让位。
     */
    @Bean
    @ConditionalOnMissingBean(LlmUsageSink.class)
    public LlmUsageSink llmUsageSink() {
        return LlmUsageSink.NOOP;
    }

    /**
     * 密钥加解密器（NFR-12）。
     *
     * <p>密钥来自环境变量 {@code TI_SECRET_KEY}；**未配置时对象仍然存在，只是
     * {@code isAvailable()=false}**——这样配置页在「没配加密密钥」时仍能展示地址与模型名，
     * 只在写密钥时明确拒绝，而不是整个页面起不来。
     */
    @Bean
    @ConditionalOnMissingBean(AesGcmCipher.class)
    public AesGcmCipher aesGcmCipher(Environment environment) {
        return AesGcmCipher.fromSecret(
                environment.getProperty(AesGcmCipher.ENV_SECRET_KEY));
    }

    @Bean
    @ConditionalOnMissingBean(LlmClient.class)
    public LlmClient llmClient(LlmConfigSource configSource,
                               LlmProperties properties,
                               LlmUsageSink usageSink,
                               Environment environment) {
        if (environment.acceptsProfiles(Profiles.of("fake-llm"))) {
            return new FakeLlmClient(properties.getFakeResponse());
        }
        return new HttpLlmClient(configSource, usageSink);
    }
}
