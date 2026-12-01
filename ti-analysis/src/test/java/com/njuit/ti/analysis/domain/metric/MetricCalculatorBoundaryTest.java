package com.njuit.ti.analysis.domain.metric;

import com.njuit.ti.common.enums.PositionCategory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.4.9：边界与口径用例（REQ-44/REQ-42 · AC-51/AC-49 · BI-12）。
 *
 * <p><b>MET-08 的倍数取 {@code max ÷ min}</b>（tasks P-22）：spec :358 只定义了极差算式，
 * 「另给倍数」没有公式。{@code max ÷ min} 与 {@code (max − min) ÷ min} 在 27 vs 3 时分别是
 * 9.0 与 8.0，界面上都写作「9 倍／8 倍」时无法分辨，故口径必须钉死在用例里。</p>
 *
 * <p><b>MET-06 只验「三类分组聚合」，不验归类</b>（tasks P-21）：分类是
 * {@code std_position.category} 的属性（db-design :258，NOT NULL + CK-07），由归一环节写入；
 * 本类拿到的入参已经是「按 (月份, 分类) 聚合好的计数」，只负责派生值与「三类互不串」。
 * 归类算法（标题/JD → 三类）在 ai-prompts 与 tasks 中均无承载，挂 P-21 待裁决。</p>
 *
 * <p><b>BI-12 的两条边界反复出现</b>：分母为 0 一律 {@code value=null} + {@code reason}，
 * 不输出 0；但「增量为 0」是真实值，必须输出 {@code 0.0}。</p>
 */
@DisplayName("2.4.9 边界与口径（REQ-44/REQ-42 · AC-51/AC-49 · BI-12）")
class MetricCalculatorBoundaryTest {

    private final MetricCalculator calculator = new MetricCalculator();

    @Nested
    @DisplayName("MET-08 区域对比：极差 = max − min，倍数 = max ÷ min（P-22）")
    class RegionCompare {

        private final List<MetricCalculator.CityCount> threeCities = List.of(
                new MetricCalculator.CityCount("杭州", 27),
                new MetricCalculator.CityCount("南京", 12),
                new MetricCalculator.CityCount("苏州", 3));

        @Test
        @DisplayName("极差 = 27 − 3 = 24，无同比/环比口径")
        void rangeIsMaxMinusMin() {
            MetricValue value = calculator.calcRegionRange(threeCities);

            assertThat(value.value()).isEqualTo(24.0);
            assertThat(value.delta()).isNull();
            assertThat(value.deltaType()).isNull();
            assertThat(value.reason()).isNull();
            assertThat(value.calculatorVersion()).isNotBlank();
        }

        @Test
        @DisplayName("倍数 = 27 ÷ 3 = 9.0（不是 (27−3)÷3 = 8.0）")
        void ratioIsMaxDividedByMin() {
            MetricValue value = calculator.calcRegionRatio(threeCities);

            assertThat(value.value()).isEqualTo(9.0);
            assertThat(value.delta()).isNull();
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("倍数按两位小数：27 ÷ 7 = 3.86，不出现 3.857142857142857")
        void ratioRoundsToTwoDecimals() {
            MetricValue value = calculator.calcRegionRatio(List.of(
                    new MetricCalculator.CityCount("杭州", 27),
                    new MetricCalculator.CityCount("苏州", 7)));

            assertThat(value.value()).isEqualTo(3.86);
        }

        @Test
        @DisplayName("只有一个城市：极差 0.0、倍数 1.0——是真实值，不是不可计算")
        void singleCityIsOne() {
            List<MetricCalculator.CityCount> one = List.of(
                    new MetricCalculator.CityCount("杭州", 40));

            assertThat(calculator.calcRegionRange(one).value()).isEqualTo(0.0);
            assertThat(calculator.calcRegionRatio(one).value()).isEqualTo(1.0);
            assertThat(calculator.calcRegionRatio(one).reason()).isNull();
        }

        @Test
        @DisplayName("最小值 0：极差照算 27，倍数不可计算（除零，BI-12）")
        void zeroMinMakesRatioUncomputable() {
            List<MetricCalculator.CityCount> withZero = List.of(
                    new MetricCalculator.CityCount("杭州", 27),
                    new MetricCalculator.CityCount("南京", 12),
                    new MetricCalculator.CityCount("苏州", 0));

            assertThat(calculator.calcRegionRange(withZero).value())
                    .as("极差是减法，最小值是 0 也照算")
                    .isEqualTo(27.0);

            MetricValue ratio = calculator.calcRegionRatio(withZero);
            assertThat(ratio.value()).as("除零不输出 0").isNull();
            assertThat(ratio.reason()).isEqualTo("最小值为0");
        }

        @Test
        @DisplayName("全部为 0：极差 0.0，倍数仍不可计算（0 ÷ 0）")
        void allZeroStillUncomputableRatio() {
            List<MetricCalculator.CityCount> allZero = List.of(
                    new MetricCalculator.CityCount("杭州", 0),
                    new MetricCalculator.CityCount("南京", 0));

            assertThat(calculator.calcRegionRange(allZero).value()).isEqualTo(0.0);
            assertThat(calculator.calcRegionRatio(allZero).value()).isNull();
            assertThat(calculator.calcRegionRatio(allZero).reason()).isEqualTo("最小值为0");
        }

        @Test
        @DisplayName("没有任何城市数据：极差与倍数都不可计算，原因写「无数据」")
        void emptyRegionIsUncomputable() {
            MetricValue range = calculator.calcRegionRange(List.of());
            MetricValue ratio = calculator.calcRegionRatio(List.of());

            assertThat(range.value()).isNull();
            assertThat(range.reason()).isEqualTo("无数据");
            assertThat(ratio.value()).isNull();
            assertThat(ratio.reason()).isEqualTo("无数据");
        }

        @Test
        @DisplayName("城市岗位数为负 → IAE（COUNT 不可能为负）")
        void negativeCityCountRejected() {
            assertThatThrownBy(() -> new MetricCalculator.CityCount("杭州", -1))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("城市名为空 → IAE（空城市会让区域对比失去维度）")
        void blankCityRejected() {
            assertThatThrownBy(() -> new MetricCalculator.CityCount("  ", 10))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("MET-06 三类分组聚合：各类独立算，不串类（P-21：不验归类）")
    class IndustryTrend {

        @Test
        @DisplayName("当月新增总量 + 环比：240 vs 200 → +20.0%，deltaType=CHAIN")
        void monthlyCountWithChain() {
            MetricValue value = calculator.calcIndustryMonthlyCount(
                    new MetricCalculator.MonthlyIndustryCounts(240, 200));

            assertThat(value.value()).isEqualTo(240.0);
            assertThat(value.delta()).isEqualTo(20.0);
            assertThat(value.deltaType()).isEqualTo(DeltaType.CHAIN);
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("分类总量 + 同比：数据与 AI 90 vs 60 → +50.0%，deltaType=YOY")
        void categoryRatioWithYoy() {
            MetricValue value = calculator.calcIndustryCategoryRatio(
                    new MetricCalculator.IndustryCategoryCounts(PositionCategory.DATA_AI, 90, 60));

            assertThat(value.value()).isEqualTo(90.0);
            assertThat(value.delta()).isEqualTo(50.0);
            assertThat(value.deltaType()).isEqualTo(DeltaType.YOY);
        }

        @Test
        @DisplayName("三类各用各的基数：+20% / +50% / −25%，合并算一个 delta 会立刻错")
        void threeCategoriesDoNotShareBase() {
            double software = calculator.calcIndustryCategoryRatio(
                    new MetricCalculator.IndustryCategoryCounts(PositionCategory.SOFTWARE, 120, 100))
                    .delta();
            double dataAi = calculator.calcIndustryCategoryRatio(
                    new MetricCalculator.IndustryCategoryCounts(PositionCategory.DATA_AI, 90, 60))
                    .delta();
            double testOps = calculator.calcIndustryCategoryRatio(
                    new MetricCalculator.IndustryCategoryCounts(PositionCategory.TEST_OPS, 30, 40))
                    .delta();

            assertThat(software).isEqualTo(20.0);
            assertThat(dataAi).isEqualTo(50.0);
            assertThat(testOps).isEqualTo(-25.0);
        }

        @Test
        @DisplayName("分类基数为 0：总量照算 90，同比不可计算（不是 0%）")
        void zeroCategoryBaseIsUncomputable() {
            MetricValue value = calculator.calcIndustryCategoryRatio(
                    new MetricCalculator.IndustryCategoryCounts(PositionCategory.DATA_AI, 90, 0));

            assertThat(value.value()).isEqualTo(90.0);
            assertThat(value.delta()).isNull();
            assertThat(value.reason()).isEqualTo("基数为0");
        }

        @Test
        @DisplayName("月度环比基数为 0：总量照算，环比不可计算")
        void zeroMonthlyBaseIsUncomputable() {
            MetricValue value = calculator.calcIndustryMonthlyCount(
                    new MetricCalculator.MonthlyIndustryCounts(240, 0));

            assertThat(value.value()).isEqualTo(240.0);
            assertThat(value.delta()).isNull();
            assertThat(value.reason()).isEqualTo("基数为0");
        }

        @Test
        @DisplayName("分类为 null → IAE（每类数字必须可回溯到一个已知分类）")
        void nullCategoryRejected() {
            assertThatThrownBy(() -> new MetricCalculator.IndustryCategoryCounts(null, 10, 5))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("负数 → IAE")
        void negativeIndustryCountsRejected() {
            assertThatThrownBy(() -> new MetricCalculator.MonthlyIndustryCounts(-1, 0))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new MetricCalculator.IndustryCategoryCounts(
                    PositionCategory.SOFTWARE, -1, 0))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("通用：入参缺失一律 IAE（业务数据缺失不抛 NPE，不返回 null）")
    class NullArguments {

        @Test
        @DisplayName("null 入参 → IAE")
        void nullArgumentsRejected() {
            assertThatThrownBy(() -> calculator.calcRegionRange(null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> calculator.calcRegionRatio(null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> calculator.calcIndustryMonthlyCount(null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> calculator.calcIndustryCategoryRatio(null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("纯函数：同一输入两次结果相同（无隐藏状态）")
        void pureCalculation() {
            List<MetricCalculator.CityCount> cities = List.of(
                    new MetricCalculator.CityCount("杭州", 27),
                    new MetricCalculator.CityCount("苏州", 3));

            assertThat(calculator.calcRegionRange(cities))
                    .isEqualTo(calculator.calcRegionRange(cities));
            assertThat(calculator.calcRegionRatio(cities))
                    .isEqualTo(calculator.calcRegionRatio(cities));
        }
    }
}
