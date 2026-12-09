package com.njuit.ti.analysis.domain.metric;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.4.11：MET-07 技能热度与 MET-09 岗位需求明细（REQ-43/REQ-45 · AC-50/AC-52 · OI-11、D-23）。
 *
 * <p><b>三项量纲不同，必须归一后才能加权</b>：频次是「次数」（量级上千）、薪资溢价是「金额」（量级上千元）、
 * 增速是「百分比」（量级几十）。直接相加等于让频次一项独吞权重——这正是 2.4.11 判据要验的第一件事，
 * 用例用「原始值之和远大于 100」反证归一确实执行了。</p>
 *
 * <p><b>归一取 Max 归一</b>（每项 ÷ 该项在候选集内的最大值，见 tasks P-24）：OI-11 只写「权重取值与
 * 归一方式」待定义，两种公式都能算，故口径必须钉死在用例里。不取 Min-Max 的理由写在
 * {@code SkillHeatCalculator} 的类注释里——min 通常极小，会把几乎所有技能挤到高位。</p>
 *
 * <p><b>权重是建议值而非已确认值</b>：spec :811 的 50/30/20 是逾期兜底建议，plan :1353 要求
 * 「默认 50/30/20 为建议值，非验收基准」。故权重携带 {@code confirmed} 标志，未确认时结果必须
 * 可被识别——不能把建议值算出的排名伪装成已定口径。</p>
 *
 * <p><b>MET-09 不输出紧缺维度</b>（D-23）：{@code PositionDetail} 只有岗位名称、需求量、同比、
 * 核心技能要求四列，用例用反射断言「无任何 {@code shortage*} 字段」——不靠肉眼看代码，
 * 因为将来加字段时没人会回来读这条注释。</p>
 */
@DisplayName("2.4.11 MET-07 技能热度 + MET-09 岗位明细（REQ-43/45 · AC-50/52）")
class SkillHeatTest {

    private final SkillHeatCalculator heatCalculator = new SkillHeatCalculator();
    private final PositionDetailRanker positionRanker = new PositionDetailRanker();

    /**
     * 三个技能，三项原始值刻意取不同量级：频次上千、溢价上千元、增速几十个百分点。
     * A 三项均为最大（归一后 1/1/1）；B 三项均为一半（0.5/0.5/0.5）；C 增速为负（−10/40）。
     */
    private static List<SkillHeatCalculator.SkillMetric> metrics() {
        return List.of(
                new SkillHeatCalculator.SkillMetric("Java", 1_200, 3_000, 40),
                new SkillHeatCalculator.SkillMetric("SQL", 600, 1_500, 20),
                new SkillHeatCalculator.SkillMetric("COBOL", 300, 0, -10));
    }

    @Nested
    @DisplayName("MET-07 归一化：三项量纲不同，不可直接相加")
    class Normalization {

        @Test
        @DisplayName("三项均为全场最大 → 100 分（满分基准 100）")
        void topInEveryDimensionScoresHundred() {
            SkillHeatCalculator.SkillHeat heat = heatCalculator.calc(metrics()).items().get(0);

            assertThat(heat.name()).isEqualTo("Java");
            assertThat(heat.score()).isEqualTo(100.0);
            assertThat(heat.rank()).isEqualTo(1);
        }

        @Test
        @DisplayName("三项均为最大值的一半 → 50 分（归一后等权，不受原始量级影响）")
        void halfOfTopScoresFifty() {
            assertThat(scoreOf("SQL")).isEqualTo(50.0);
        }

        @Test
        @DisplayName("不是原始值加权：1200+3000+40 若直接相加会是 4240，远超满分 100")
        void rawSumWouldExplodeTheScale() {
            double rawSum = 1_200 + 3_000 + 40;

            assertThat(rawSum).isGreaterThan(100.0);
            assertThat(scoreOf("Java")).isLessThanOrEqualTo(100.0);
        }

        @Test
        @DisplayName("负增速拉低得分：COBOL 频次归一 0.25、增速 −10/40 = −0.25 → 5.0 分")
        void negativeGrowthPullsScoreDown() {
            assertThat(scoreOf("COBOL")).isEqualTo(5.0);
        }

        @Test
        @DisplayName("三项全为 0 → 0.0 分（真实最低分，不是不可计算）")
        void allZeroIsRealZero() {
            List<SkillHeatCalculator.SkillMetric> zero =
                    List.of(new SkillHeatCalculator.SkillMetric("冷门技能", 0, 0, 0));

            SkillHeatCalculator.SkillHeat heat = heatCalculator.calc(zero).items().get(0);

            assertThat(heat.score()).isEqualTo(0.0);
        }

        @Test
        @DisplayName("候选集为空 → 空结果，不抛异常（没有技能是合法状态）")
        void emptyCandidatesYieldEmptyResult() {
            assertThat(heatCalculator.calc(List.of()).items()).isEmpty();
        }
    }

    @Nested
    @DisplayName("MET-07 权重：外置、和必须为 1、未确认须可识别")
    class Weights {

        @Test
        @DisplayName("默认建议权重 = 频次 50% / 薪资溢价 20% / 增速 30%（spec :811）")
        void suggestedWeightsMatchSpec() {
            SkillHeatCalculator.WeightConfig suggested = SkillHeatCalculator.WeightConfig.suggested();

            assertThat(suggested.frequency()).isEqualTo(0.5);
            assertThat(suggested.salaryPremium()).isEqualTo(0.2);
            assertThat(suggested.growth()).isEqualTo(0.3);
            assertThat(suggested.confirmed()).isFalse();
        }

        @Test
        @DisplayName("改权重后结果按预期变化：频次占 100% 时「全场频次最高」拿满分，占 20% 时拿 20 分")
        void weightsDriveTheScore() {
            List<SkillHeatCalculator.SkillMetric> one =
                    List.of(new SkillHeatCalculator.SkillMetric("Java", 1_200, 0, 0));

            assertThat(heatCalculator.calc(one,
                    new SkillHeatCalculator.WeightConfig(1.0, 0.0, 0.0, true)).items().get(0).score())
                    .isEqualTo(100.0);
            assertThat(heatCalculator.calc(one,
                    new SkillHeatCalculator.WeightConfig(0.2, 0.3, 0.5, true)).items().get(0).score())
                    .isEqualTo(20.0);
        }

        @Test
        @DisplayName("权重和不为 1 → IAE（0.5+0.5+0.5=1.5 会让满分不再是 100）")
        void weightsMustSumToOne() {
            assertThatThrownBy(() -> new SkillHeatCalculator.WeightConfig(0.5, 0.5, 0.5, true))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("1");
        }

        @Test
        @DisplayName("负权重 → IAE")
        void negativeWeightRejected() {
            assertThatThrownBy(() -> new SkillHeatCalculator.WeightConfig(1.2, -0.1, -0.1, true))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("权重未确认 → 结果带标记，不能把建议值算出的排名伪装成已定口径")
        void unconfirmedWeightsAreMarked() {
            SkillHeatCalculator.SkillHeatResult result = heatCalculator.calc(metrics());

            assertThat(result.weights().confirmed()).isFalse();
            assertThat(result.weights().frequency()).isEqualTo(0.5);
        }

        @Test
        @DisplayName("权重已确认 → 标记为 true")
        void confirmedWeightsPassThrough() {
            SkillHeatCalculator.SkillHeatResult result = heatCalculator.calc(metrics(),
                    new SkillHeatCalculator.WeightConfig(0.5, 0.2, 0.3, true));

            assertThat(result.weights().confirmed()).isTrue();
        }
    }

    @Nested
    @DisplayName("MET-07 排名与三项构成（AC-50「三项构成可展开查看」）")
    class RankingAndContributions {

        @Test
        @DisplayName("按得分降序给名次：100 / 50 / 5 → 1 / 2 / 3")
        void ranksDescending() {
            SkillHeatCalculator.SkillHeatResult result = heatCalculator.calc(metrics());

            assertThat(result.items()).extracting(SkillHeatCalculator.SkillHeat::name)
                    .containsExactly("Java", "SQL", "COBOL");
            assertThat(result.items()).extracting(SkillHeatCalculator.SkillHeat::rank)
                    .containsExactly(1, 2, 3);
        }

        @Test
        @DisplayName("同分按技能名升序，保证同一输入两次输出一致")
        void tiesBrokenByName() {
            List<SkillHeatCalculator.SkillMetric> ties = List.of(
                    new SkillHeatCalculator.SkillMetric("Zeta", 100, 100, 100),
                    new SkillHeatCalculator.SkillMetric("Alpha", 100, 100, 100));

            assertThat(heatCalculator.calc(ties).items())
                    .extracting(SkillHeatCalculator.SkillHeat::name)
                    .containsExactly("Alpha", "Zeta");
        }

        @Test
        @DisplayName("三项构成可展开：各带原始值、归一值、权重与贡献分，贡献分之和等于总分")
        void contributionsAddUpToScore() {
            SkillHeatCalculator.SkillHeat heat = heatCalculator.calc(metrics()).items().get(0);

            assertThat(heat.contributions()).hasSize(3);
            assertThat(heat.contributions()).extracting(SkillHeatCalculator.Contribution::component)
                    .containsExactly("需求频次", "薪资溢价", "需求增速");
            assertThat(heat.contributions()).extracting(SkillHeatCalculator.Contribution::normalized)
                    .containsExactly(1.0, 1.0, 1.0);

            double sum = heat.contributions().stream()
                    .mapToDouble(SkillHeatCalculator.Contribution::points).sum();
            assertThat(sum).isCloseTo(heat.score(), org.assertj.core.data.Offset.offset(0.01));
        }

        @Test
        @DisplayName("原始值随构成一并返回，界面可显示「1200 次 / 3000 元 / 40%」")
        void contributionsKeepRawValues() {
            SkillHeatCalculator.SkillHeat heat = heatCalculator.calc(metrics()).items().get(0);

            assertThat(heat.contributions()).extracting(SkillHeatCalculator.Contribution::raw)
                    .containsExactly(1_200.0, 3_000.0, 40.0);
        }

        @Test
        @DisplayName("null 候选列表或 null 元素 → IAE")
        void nullCandidatesRejected() {
            assertThatThrownBy(() -> heatCalculator.calc(null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> heatCalculator.calc(Arrays.asList(
                    new SkillHeatCalculator.SkillMetric("Java", 1, 1, 1), null)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("MET-09 岗位需求明细：降序、同比、无紧缺维度（D-23）")
    class PositionDetailRanking {

        private static List<PositionDetailRanker.PositionRankInput> positions() {
            return List.of(
                    new PositionDetailRanker.PositionRankInput("前端开发工程师", 120, 100, List.of("Vue", "TS")),
                    new PositionDetailRanker.PositionRankInput("Java 开发工程师", 300, 200, List.of("Java", "Spring")),
                    new PositionDetailRanker.PositionRankInput("测试工程师", 80, 0, List.of("自动化")));
        }

        @Test
        @DisplayName("按需求量降序：300 / 120 / 80")
        void sortedByDemandDescending() {
            assertThat(positionRanker.rank(positions()))
                    .extracting(PositionDetailRanker.PositionDetail::positionName)
                    .containsExactly("Java 开发工程师", "前端开发工程师", "测试工程师");
        }

        @Test
        @DisplayName("同比 = (本期 − 同期)/同期×100：300 vs 200 → +50.0；120 vs 100 → +20.0")
        void yearOverYearComputed() {
            List<PositionDetailRanker.PositionDetail> details = positionRanker.rank(positions());

            assertThat(details.get(0).yoy()).isEqualTo(50.0);
            assertThat(details.get(1).yoy()).isEqualTo(20.0);
        }

        @Test
        @DisplayName("同期为 0 → yoy=null + reason，不输出 0% 冒充「没有增长」（BI-12）")
        void zeroBaselineIsUncomputable() {
            PositionDetailRanker.PositionDetail detail = positionRanker.rank(positions()).get(2);

            assertThat(detail.positionName()).isEqualTo("测试工程师");
            assertThat(detail.yoy()).isNull();
            assertThat(detail.yoyReason()).isNotBlank();
        }

        @Test
        @DisplayName("同需求量按岗位名升序，保证同一输入两次输出一致")
        void tiesBrokenByPositionName() {
            List<PositionDetailRanker.PositionRankInput> ties = List.of(
                    new PositionDetailRanker.PositionRankInput("乙岗位", 100, 100, List.of()),
                    new PositionDetailRanker.PositionRankInput("甲岗位", 100, 100, List.of()));

            assertThat(positionRanker.rank(ties))
                    .extracting(PositionDetailRanker.PositionDetail::positionName)
                    .containsExactly("乙岗位", "甲岗位");
        }

        @Test
        @DisplayName("核心技能原样透传：本类不判定「核心」，判定属抽取与归一（BI-11）")
        void coreSkillsPassThrough() {
            assertThat(positionRanker.rank(positions()).get(0).coreSkills())
                    .containsExactly("Java", "Spring");
        }

        @Test
        @DisplayName("反射断言：PositionDetail 无任何 shortage* 字段（D-23，本期不做紧缺指数与状态）")
        void noShortageField() {
            assertThat(Arrays.stream(PositionDetailRanker.PositionDetail.class.getRecordComponents())
                    .map(RecordComponent::getName)
                    .filter(name -> name.toLowerCase().contains("shortage")))
                    .isEmpty();
        }

        @Test
        @DisplayName("明细字段集合固定：展示四列（含覆盖城市）+ 同比两字段保留（v3.17）")
        void exactlyFourDisplayColumns() {
            // v3.17：界面上「同比 + 同比原因」换成「覆盖城市」，两个同比字段仍在响应里
            // （口径没废，有跨年数据可换回），故集合是六个 name 而不是五个。
            assertThat(Arrays.stream(PositionDetailRanker.PositionDetail.class.getRecordComponents())
                    .map(RecordComponent::getName))
                    .containsExactlyInAnyOrder(
                            "positionName", "demandCount", "yoy", "yoyReason", "coreSkills", "cities");
        }

        @Test
        @DisplayName("null 入参 → IAE")
        void nullArgumentsRejected() {
            assertThatThrownBy(() -> positionRanker.rank(null))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    private double scoreOf(String skillName) {
        return heatCalculator.calc(metrics()).items().stream()
                .filter(heat -> heat.name().equals(skillName))
                .findFirst()
                .orElseThrow()
                .score();
    }
}
