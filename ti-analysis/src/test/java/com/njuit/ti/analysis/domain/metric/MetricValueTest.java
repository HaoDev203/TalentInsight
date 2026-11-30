package com.njuit.ti.analysis.domain.metric;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 2.1.7 指标值对象测试。
 *
 * <p>依据：{@code plan.md} §3.6「`MetricValue` = 值 + 变化量 + 变化类型 + 不可计算原因 + 口径版本」
 * （:336）、§5.4「返回 {value, delta, deltaType(同比/环比/PP), calculatorVersion}」（:696/:702）、
 * BI-11「口径唯一」、BI-12「不可计算显式，禁止以 0 代填」。</p>
 *
 * <p>2.1.8 的 {@code MetricCode} 九项按 {@code spec.md} :346 的 MET-01~04、MET-06~10
 * 逐一对应（MET-05 已随 SCN-05 裁撤）。</p>
 */
class MetricValueTest {

    private static final String VERSION = "METRIC-V1";

    @Test
    @DisplayName("value 为 null 且无 reason → 构造即抛（拦住「返回 0」）")
    void nullValueMustCarryReason() {
        assertThatThrownBy(() -> new MetricValue(null, null, null, null, VERSION))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("reason");
    }

    @Test
    @DisplayName("value 为 null 但有 reason → 合法，reasons 可读")
    void nullValueWithReasonIsAllowed() {
        MetricValue value = new MetricValue(null, null, null, "课程技能标签基线未提供", VERSION);
        assertThat(value.value()).isNull();
        assertThat(value.reason()).isEqualTo("课程技能标签基线未提供");
    }

    @Test
    @DisplayName("calculatorVersion 必填（BI-11 口径唯一）")
    void calculatorVersionIsRequired() {
        assertThatThrownBy(() -> new MetricValue(120d, 20d, DeltaType.YOY, null, " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("calculatorVersion");
        assertThatThrownBy(() -> new MetricValue(120d, 20d, DeltaType.YOY, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("value 非 null 时无需 reason")
    void normalValueNeedsNoReason() {
        MetricValue value = new MetricValue(120d, 20d, DeltaType.YOY, null, VERSION);
        assertThat(value.value()).isEqualTo(120d);
        assertThat(value.deltaType()).isEqualTo(DeltaType.YOY);
    }

    @Test
    @DisplayName("DeltaType 恰 3 值：同比 / 环比 / PP")
    void deltaTypeHasExactlyThreeValues() {
        assertThat(Arrays.stream(DeltaType.values()).map(DeltaType::code).toList())
                .containsExactly("同比", "环比", "PP");
    }

    @Test
    @DisplayName("MetricCode 九项与 spec MET 编号一一对应，无增删")
    void metricCodeHasNineValuesMatchingSpec() {
        assertThat(Arrays.stream(MetricCode.values()).map(MetricCode::code).toList())
                .containsExactly("MET-01", "MET-02", "MET-03", "MET-04",
                        "MET-06", "MET-07", "MET-08", "MET-09", "MET-10");
    }

    @Test
    @DisplayName("MetricCode 不含已裁撤的 MET-05")
    void metricCodeDoesNotContainRetiredMet05() {
        List<String> codes = Arrays.stream(MetricCode.values()).map(MetricCode::code).toList();
        assertThat(codes).doesNotContain("MET-05");
        assertThat(codes).hasSize(9);
    }
}
