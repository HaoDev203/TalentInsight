package com.njuit.ti.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.njuit.ti.common.enums.DataScope;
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
 */
@ControllerAdvice
public class FieldMaskAdvice implements ResponseBodyAdvice<Object> {

    /** 教师聚合响应中禁止出现的字段（plan 7.3 原文三类）。 */
    public static final Set<String> MASKED_FIELDS = Set.of(
            "enterpriseName", "postUrl", "enterpriseId");

    private final ObjectMapper mapper = new ObjectMapper();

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
