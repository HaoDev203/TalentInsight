package com.njuit.ti.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.njuit.ti.common.enums.DataScope;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 聚合响应的字段级裁剪（tasks 5.2.5；plan 7.3、BI-08）。
 *
 * <p>教师的数据范围是「校内明细 + 校外聚合」：spec 4.3 判定「能唯一定位到某校外企业」
 * 即属明细，故聚合接口返回前必须剔除三类字段。<b>三类字段名集中定义一处</b>
 * （{@link #MASKED_FIELDS}），不散落在各个 Controller 里——散落就必然漏一处，而漏一处
 * 不会报错、只会安静地多返回一列。
 *
 * <p>只作用于 {@link DataScope#CAMPUS_DETAIL_OUTSIDE_AGGREGATE}；非教师角色、
 * 以及 {@link AuthContextHolder} 为空（test profile 未装配闸门）时原样返回，不受影响。
 *
 * <p><b>ObjectMapper 必须用容器里那一个，不能自己 {@code new}</b>（v4.71 实测修复）：
 * 原实现 `new ObjectMapper()` 没注册 Java 8 时间模块，`convertValue` 遇到带
 * `LocalDateTime` 的字段直接抛 `IllegalArgumentException`，而 Spring 又把它包成 50000
 * 「系统错误」。症状极具迷惑性——**同一个接口，leader 调 200、teacher 调 500**：
 * leader 的 dataScope 是 ALL，走到第 50 行就原样返回；只有 teacher 会真的执行
 * `convertValue`。课程建议列表因此「审批一条就整页崩」，因为审批后才有了
 * `approvedAt` 值。用容器实例还能保证裁剪结果与最终序列化口径一致（Long→String 等）。
 */
@ControllerAdvice
public class FieldMaskAdvice implements ResponseBodyAdvice<Object> {

    /** 教师聚合响应中禁止出现的字段（plan 7.3 原文三类）。 */
    public static final Set<String> MASKED_FIELDS = Set.of(
            "enterpriseName", "postUrl", "enterpriseId");

    private final ObjectMapper mapper;

    /**
     * 生产构造：取容器里的 {@link ObjectMapper}（由 Jackson 自动配置提供，已注册 JavaTime 模块）。
     *
     * <p>用 {@link ObjectProvider} 而不是强制注入，是因为本类被
     * {@code TiCommonAutoConfiguration} 无条件 {@code @Import}：在没有 Web/Jackson 自动配置的
     * 轻量上下文（`ApplicationContextRunner` 那类）里，强制注入会让**整个上下文起不来**。
     * 这与「无 JWT 密钥也要能启动」是同一条纪律——能启动、但在缺依赖时退到安全默认，
     * 而不是把已经验收的启动基线打掉。取不到时退回带 JavaTime 模块的实例（不退回裸
     * `ObjectMapper`，那正是本类被修的那个故障）。
     */
    @Autowired
    public FieldMaskAdvice(ObjectProvider<ObjectMapper> mapperProvider) {
        ObjectMapper provided = mapperProvider.getIfAvailable();
        this.mapper = provided != null
                ? provided
                : new ObjectMapper().registerModule(new JavaTimeModule());
    }

    /** 单测用：直接给定 mapper，避免为一条断言搭整个 Spring 上下文。 */
    FieldMaskAdvice(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean supports(MethodParameter returnType,
                            Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType,
                                  MediaType selectedContentType,
                                  Class<? extends HttpMessageConverter<?>> selectedConverterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        AuthContext context = AuthContextHolder.get();
        if (body == null || context == null
                || context.dataScope() != DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE) {
            return body;
        }
        Object tree = mapper.convertValue(body, Object.class);
        strip(tree);
        return tree;
    }

    @SuppressWarnings("unchecked")
    private void strip(Object node) {
        if (node instanceof Map<?, ?> map) {
            ((Map<String, Object>) map).keySet().removeIf(MASKED_FIELDS::contains);
            for (Object value : map.values()) {
                strip(value);
            }
        } else if (node instanceof List<?> list) {
            for (Object value : list) {
                strip(value);
            }
        }
    }
}
