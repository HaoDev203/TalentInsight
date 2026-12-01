package com.njuit.ti.analysis.domain.metric;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.4.7：MET-10 数据质量（REQ-46 · AC-53）。
 *
 * <p><b>本文件暂存、未参与编译。</b>2026-11-30 人类裁决「2.4.8 先只实现 MET-02，MET-10 先不动」，
 * 而本类引用的 {@code DataQualityCounts} 与 {@code calcDataQuality} 尚未落地；若留在
 * {@code MetricCalculatorRatioTest} 里，整个测试模块会编译失败，MET-02 也就无法单独转绿。
 * 故暂存于 {@code src/test/resources/pending/} 并加 {@code .txt} 后缀——Maven 只编译
 * {@code src/test/java} 下的 {@code .java}，此处不会被编译，但用例内容完整保留。</p>
 *
 * <p><b>恢复方式：</b>实现 {@code calcDataQuality} 后，把本文件去掉 {@code .txt} 后缀、
 * 移回 {@code src/test/java/com/njuit/ti/analysis/domain/metric/} 即可，无需改写断言。</p>
 *
 * <p><b>口径：</b>质量 = 软件相关岗位 ÷ 导入的全部数据（AC-53 的 800/1000 = 80.0%）。
 * 分母为 0 → 不可计算（BI-12）；分子为 0 → 真实的 0%，两者严格区分。
 * MET-10 的「覆盖」无计算对象，见 tasks P-20，本类不覆盖。</p>
 */
@DisplayName("2.4.7 MET-10 数据质量（REQ-46 · AC-53）")
class MetricCalculatorQualityTest {

    private final MetricCalculator calculator = new MetricCalculator();

    @Test
    @DisplayName("导入 1000 条、其中 800 条软件相关 → 80.0%")
    void qualityIsEightyPercent() {
        MetricValue value = calculator.calcDataQuality(
                new MetricCalculator.DataQualityCounts(1_000, 800));

        assertThat(value.value()).isEqualTo(80.0);
        assertThat(value.delta()).isNull();
        assertThat(value.deltaType()).isNull();
        assertThat(value.reason()).isNull();
        assertThat(value.calculatorVersion()).isNotBlank();
    }

    @Test
    @DisplayName("分母为 0（没有导入数据）→ value=null + reason，不输出 0%（BI-12）")
    void zeroImportedIsUncomputable() {
        MetricValue value = calculator.calcDataQuality(
                new MetricCalculator.DataQualityCounts(0, 0));

        assertThat(value.value()).isNull();
        assertThat(value.reason()).isNotBlank();
    }

    @Test
    @DisplayName("软件相关为 0 → 0.0，是真实的 0%，与「不可计算」严格区分")
    void zeroSoftwareIsARealZero() {
        MetricValue value = calculator.calcDataQuality(
                new MetricCalculator.DataQualityCounts(1_000, 0));

        assertThat(value.value()).isEqualTo(0.0);
        assertThat(value.reason()).isNull();
    }

    @Test
    @DisplayName("全部软件相关 → 100.0%（占比不会超过 100）")
    void allSoftwareIsHundred() {
        MetricValue value = calculator.calcDataQuality(
                new MetricCalculator.DataQualityCounts(1_000, 1_000));

        assertThat(value.value()).isEqualTo(100.0);
    }

    @Test
    @DisplayName("800/1001 → 79.92（两位小数，不出现浮点尾噪）")
    void roundsToTwoDecimals() {
        MetricValue value = calculator.calcDataQuality(
                new MetricCalculator.DataQualityCounts(1_001, 800));

        assertThat(value.value()).isEqualTo(79.92);
    }

    @Test
    @DisplayName("软件相关数大于导入总数 → IAE（分子分母不同源，说明聚合写错了）")
    void softwareExceedingImportedRejected() {
        assertThatThrownBy(() -> new MetricCalculator.DataQualityCounts(1_000, 1_001))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("聚合值为 null → IAE（业务数据缺失不抛 NPE）")
    void nullCountsRejected() {
        assertThatThrownBy(() -> calculator.calcDataQuality(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("负数 → IAE（COUNT 不可能为负）")
    void negativeRejected() {
        assertThatThrownBy(() -> new MetricCalculator.DataQualityCounts(-1, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MetricCalculator.DataQualityCounts(0, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
