package com.njuit.ti.common.config;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.TimeZone;

/**
 * 全局序列化约定（tasks 1.2.8、plan 6.1「时间」行、spec B.0）。
 *
 * <p>为什么不各服务各写一份 {@code ObjectMapper}：一处不一致就会出现「同一个时间字段，
 * 报告服务输出带偏移、分析服务输出时间戳数组」，前端只能按服务写两套解析。
 *
 * <p>用 {@link Jackson2ObjectMapperBuilderCustomizer} 而不是直接定义 {@code ObjectMapper} Bean：
 * 后者会顶掉 Boot 的整套默认配置（含其自动注册的模块），升级 Boot 时行为静默漂移。
 */
@Configuration(proxyBeanMethods = false)
public class JacksonConfig {

    /** 业务时区固定东八区，与服务器所在时区无关（plan 6.1「统一东八区」）。 */
    public static final String TIME_ZONE = "Asia/Shanghai";

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer tiJacksonCustomizer() {
        return builder -> {
            builder.timeZone(TimeZone.getTimeZone(TIME_ZONE));

            // 保留 null：业务上「未标注」≠「值为 0」，剔除后前端无法区分（spec B.0、DB-CF-03）
            builder.serializationInclusion(JsonInclude.Include.ALWAYS);

            // ISO-8601 字符串，而不是 [2026,11,23,10,30] 这种数组
            builder.featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
            builder.modulesToInstall(new JavaTimeModule());

            // Long → 字符串：JS 安全整数上限 2^53-1，雪花 ID 按数字下发会丢精度。
            // 基本类型 long 与包装类型 Long 都要登记，只登记一个会漏掉另一种。
            builder.serializerByType(Long.class, com.fasterxml.jackson.databind.ser.std.ToStringSerializer.instance);
            builder.serializerByType(Long.TYPE, com.fasterxml.jackson.databind.ser.std.ToStringSerializer.instance);
        };
    }
}
