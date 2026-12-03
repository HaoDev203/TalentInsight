package com.njuit.ti.common.security;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 5.2.5 精简验证：教师聚合响应剔除三类字段，非教师与无上下文不受影响。 */
@DisplayName("5.2.5 聚合响应字段裁剪")
class FieldMaskAdviceTest {

    private final FieldMaskAdvice advice = new FieldMaskAdvice();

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
}
