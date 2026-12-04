package com.njuit.ti.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/** 5.2.5 精简验证：教师聚合响应剔除三类字段，非教师与无上下文不受影响。 */
@DisplayName("5.2.5 聚合响应字段裁剪")
class FieldMaskAdviceTest {

    /**
     * 用带 JavaTimeModule 的 mapper：生产环境注入的是容器实例（同样带该模块），
     * 这里复现同一边界，否则测不出「带 LocalDateTime 的响应会 500」这个真实故障。
     */
    private final FieldMaskAdvice advice =
            new FieldMaskAdvice(new ObjectMapper().registerModule(new JavaTimeModule()));

    @AfterEach
    void clean() {
        AuthContextHolder.clear();
    }

    private static Map<String, Object> body() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("city", "南京");
        row.put("enterpriseName", "某某科技");
        row.put("postUrl", "https://example.com/jd/1");
        row.put("enterpriseId", 42);
        row.put("headcount", 100);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("rows", List.of(row));
        return payload;
    }

    @Test
    @DisplayName("教师：三类字段集中定义且被剔除，其余字段保留")
    void teacherFieldsAreMasked() {
        AuthContextHolder.set(new AuthContext(1L, Set.of(RoleCode.TEACHER),
                DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE));
        Object result = advice.beforeBodyWrite(body(), null, null, null, null, null);
        Map<?, ?> out = (Map<?, ?>) result;
        Map<?, ?> row = (Map<?, ?>) ((List<?>) out.get("rows")).get(0);
        for (String masked : FieldMaskAdvice.MASKED_FIELDS) {
            assertThat(row.containsKey(masked)).isFalse();
        }
        assertThat(row.get("city")).isEqualTo("南京");
        assertThat(row.get("headcount")).isEqualTo(100);
        assertThat(FieldMaskAdvice.MASKED_FIELDS).containsExactlyInAnyOrder(
                "enterpriseName", "postUrl", "enterpriseId");
    }

    @Test
    @DisplayName("非教师角色与无上下文：原样返回，不受影响")
    void othersUntouched() {
        Map<String, Object> original = body();
        assertThat(advice.beforeBodyWrite(original, null, null, null, null, null))
                .isSameAs(original);
        AuthContextHolder.set(new AuthContext(2L, Set.of(RoleCode.DATA_ANALYST), DataScope.ALL));
        assertThat(advice.beforeBodyWrite(original, null, null, null, null, null))
                .isSameAs(original);
    }

    @Test
    @DisplayName("响应含 LocalDateTime 时不抛异常（v4.71：缺 JavaTimeModule 会 500）")
    void javaTimeFieldsAreSerializable() {
        AuthContextHolder.set(new AuthContext(1L, Set.of(RoleCode.TEACHER),
                DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE));
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", "Spring 实训案例");
        row.put("enterpriseName", "某某科技");
        row.put("approvedAt", LocalDateTime.of(2026, 12, 4, 15, 10));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("rows", List.of(row));

        assertThatCode(() -> advice.beforeBodyWrite(payload, null, null, null, null, null))
                .doesNotThrowAnyException();
    }
}
