package com.njuit.ti.analysis.domain.metric;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.4.5：MET-01 去重岗位数（同比/环比）与 MET-04 企业主体数、覆盖城市数（季度新增）。
 *
 * <p>每个指标一条「手写 SQL 期望值 ↔ 计算函数」对拍用例：SQL 的期望值写死在断言里，
 * 计算函数只吃「已聚合的三/两个基础值」，两者互不引用，避免「自己算一遍再自证通过」。
 *
 * <p>三条口径不能凭感觉改：
 * <ul>
 *   <li><b>MET-01 是百分比，MET-04 是绝对家数</b>（spec :352 与 :355）。同一个 {@code delta}
 *       字段承载两种量纲，靠 {@code deltaType} 与指标编码区分：AC-57 要求显示「季度新增 416」，
 *       不是「+1.49%」。把 MET-04 也做成百分比是这条最容易踩的坑；</li>
 *   <li><b>「基数为 0」与「增量为 0」是两件事</b>（BI-12）。比率的分母为 0 → {@code delta=null}
 *       加原因；而本期与基期相等 → {@code delta=0.0}，这是一个可计算的真实值。两者都写成 0
 *       或都写成 null，都会让看板把「没变化」和「算不出」混为一谈；</li>
 *   <li><b>绝对增量不以基数为分母</b>：上期 0 家、本期 28416 家时，季度新增就是 28416，
 *       这不是「漏判基数 0」，而是口径不同——只有比率类才受基数 0 限制。</li>
 * </ul>
 */
@DisplayName("2.4.5 计数类指标（REQ-37/REQ-40 · AC-44/AC-45/AC-57 · plan 4.4）")
class MetricCalculatorCountTest {

    private final MetricCalculator calculator = new MetricCalculator();

    @Nested
    @DisplayName("MET-01 去重后岗位数量（spec :352）")
    class PositionCount {

        /**
         * 手写 SQL 期望值：
         * {@code SELECT COUNT(DISTINCT std_position_id) FROM mth_demand WHERE stat_month IN ('2026-07','2026-08','2026-09')}
         * → 128640；同期（2025 Q3）→ 120000；上期（2026 Q2）→ 124000。
         */
        private final MetricCalculator.PositionCounts counts =
                new MetricCalculator.PositionCounts(128_640, 120_000, 124_000);

        @Test
        @DisplayName("同比 = (本期−同期)/同期×100%：(128640−120000)/120000 = +7.2%")
        void yearOnYearIsPercentage() {
            MetricValue value = calculator.calcPositionCount(counts);

            assertThat(value.value()).isEqualTo(128_640.0);
            // 分母取「同期」而非「上期」：(128640−124000)/124000 = 3.74%，两者可区分
            assertThat(value.delta()).isEqualTo(7.2);
            assertThat(value.deltaType()).isEqualTo(DeltaType.YOY);
            assertThat(value.reason()).isNull();
            assertThat(value.calculatorVersion()).isNotBlank();
        }

        @Test
        @DisplayName("环比 = (本期−上期)/上期×100%：4640/124000 = +3.74%（两位小数，不出现浮点尾噪）")
        void chainIsPercentage() {
            MetricValue value = calculator.calcPositionCountChain(counts);

            assertThat(value.value()).isEqualTo(128_640.0);
            assertThat(value.delta()).isEqualTo(3.74);
            assertThat(value.deltaType()).isEqualTo(DeltaType.CHAIN);
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("同比基数为 0 → delta=null + 原因「基数为0」，value 照常返回（BI-12）")
        void yearOnYearWithZeroBaselineIsNotComputable() {
            MetricValue value = calculator.calcPositionCount(
                    new MetricCalculator.PositionCounts(128_640, 0, 124_000));

            assertThat(value.value()).isEqualTo(128_640.0);
            assertThat(value.delta()).isNull();
            assertThat(value.reason()).isEqualTo("基数为0");
            assertThat(value.deltaType()).isEqualTo(DeltaType.YOY);
        }

        @Test
        @DisplayName("环比基数为 0 → 同样不可计算，且不因同比可算就把环比填成 0")
        void chainWithZeroBaselineIsNotComputable() {
            MetricValue value = calculator.calcPositionCountChain(
                    new MetricCalculator.PositionCounts(128_640, 120_000, 0));

            assertThat(value.delta()).isNull();
            assertThat(value.reason()).isEqualTo("基数为0");
            assertThat(value.deltaType()).isEqualTo(DeltaType.CHAIN);
        }

        @Test
        @DisplayName("本期与上期相等 → delta=0.0，不是 null（「没变化」≠「算不出」）")
        void unchangedPeriodGivesZeroNotReason() {
            MetricValue value = calculator.calcPositionCountChain(
                    new MetricCalculator.PositionCounts(128_640, 120_000, 128_640));

            assertThat(value.delta()).isEqualTo(0.0);
            assertThat(value.reason()).isNull();
        }
    }

    @Nested
    @DisplayName("MET-04 去重后企业主体数量（spec :355、AC-57）")
    class EnterpriseCount {

        /**
         * 手写 SQL 期望值：
         * {@code SELECT COUNT(*) FROM ent_enterprise WHERE ...} 本季度 → 28416，上季度 → 28000，
         * 季度新增 = 28416 − 28000 = 416。
         */
        @Test
        @DisplayName("季度新增是绝对家数 416，不是百分比（AC-57 的原文数值）")
        void quarterAddedIsAbsoluteCount() {
            MetricValue value = calculator.calcEnterpriseCount(
                    new MetricCalculator.EnterpriseCounts(28_416, 28_000));

            assertThat(value.value()).isEqualTo(28_416.0);
            assertThat(value.delta()).isEqualTo(416.0);
            assertThat(value.deltaType()).isEqualTo(DeltaType.CHAIN);
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("企业减少时增量为负：28416 − 28500 = −84")
        void shrinkingEnterpriseBaseGivesNegativeDelta() {
            MetricValue value = calculator.calcEnterpriseCount(
                    new MetricCalculator.EnterpriseCounts(28_416, 28_500));

            assertThat(value.delta()).isEqualTo(-84.0);
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("上季度 0 家 → 增量 = 本期（绝对增量不以基数为分母，不套「基数为0」）")
        void zeroPreviousQuarterStillHasAbsoluteDelta() {
            MetricValue value = calculator.calcEnterpriseCount(
                    new MetricCalculator.EnterpriseCounts(28_416, 0));

            assertThat(value.value()).isEqualTo(28_416.0);
            assertThat(value.delta()).isEqualTo(28_416.0);
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("覆盖城市数 = 时间范围内企业分布的城市数，无同比/环比口径")
        void cityCountHasNoDelta() {
            MetricValue value = calculator.calcCityCount(27);

            assertThat(value.value()).isEqualTo(27.0);
            assertThat(value.delta()).isNull();
            assertThat(value.deltaType()).isNull();
            // 有值且没有变化口径时，reason 必须为空——不能借 reason 传别的信息
            assertThat(value.reason()).isNull();
            assertThat(value.calculatorVersion()).isNotBlank();
        }
    }

    @Nested
    @DisplayName("输入边界：聚合值由 SQL 给出，负数与缺参属调用错误")
    class InputBoundary {

        @Test
        @DisplayName("聚合值为 null → IAE（业务数据缺失不抛 NPE）")
        void nullCountsRejected() {
            assertThatThrownBy(() -> calculator.calcPositionCount(null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> calculator.calcPositionCountChain(null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> calculator.calcEnterpriseCount(null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("任一基础聚合为负 → IAE（COUNT 不可能为负，说明上游聚合写错了）")
        void negativeCountsRejected() {
            assertThatThrownBy(() -> new MetricCalculator.PositionCounts(-1, 0, 0))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new MetricCalculator.PositionCounts(1, -1, 0))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new MetricCalculator.PositionCounts(1, 0, -1))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new MetricCalculator.EnterpriseCounts(1, -1))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> calculator.calcCityCount(-1))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("同一输入重复调用结果相同：计算无状态，口径不受调用顺序影响")
        void calculationIsPure() {
            MetricCalculator.PositionCounts counts = new MetricCalculator.PositionCounts(128_640, 120_000, 124_000);

            assertThat(calculator.calcPositionCount(counts)).isEqualTo(calculator.calcPositionCount(counts));
            assertThat(calculator.calcPositionCount(counts).delta())
                    .isNotEqualTo(calculator.calcPositionCountChain(counts).delta());
        }
    }
}
