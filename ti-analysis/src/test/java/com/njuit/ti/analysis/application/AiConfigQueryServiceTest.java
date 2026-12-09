package com.njuit.ti.analysis.application;

import com.njuit.ti.common.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 4.4.19 / AC-71：时间窗参数的边界（plan 6.2 的 {@code days}）。
 *
 * <p>上限 90 天不是洁癖：`ai_call_log` 按日分组时，窗口越大扫描的行越多，
 * 一个 `days=99999` 就能把看板变成一次全表扫描——而那只是个查询参数。
 *
 * <p>缺省 7 天与 plan 6.2 的接口契约一致；把缺省值放在服务端而不是前端，
 * 是为了让「不带参数」也有确定的语义，而不是由每个调用方各写一个默认值。
 */
@DisplayName("4.4.19 用量时间窗边界（AC-71）")
class AiConfigQueryServiceTest {

    @Test
    @DisplayName("缺省 7 天；1 与 90 是合法边界")
    void acceptsBoundaries() {
        assertThat(AiConfigQueryService.normalize(null)).isEqualTo(7);
        assertThat(AiConfigQueryService.normalize(1)).isEqualTo(1);
        assertThat(AiConfigQueryService.normalize(90)).isEqualTo(90);
    }

    @Test
    @DisplayName("0、负数、超过 90：40001，不是悄悄截断")
    void rejectsOutOfRange() {
        assertThatThrownBy(() -> AiConfigQueryService.normalize(0))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("1~90");
        assertThatThrownBy(() -> AiConfigQueryService.normalize(-1))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> AiConfigQueryService.normalize(91))
                .isInstanceOf(BusinessException.class);
    }
}
