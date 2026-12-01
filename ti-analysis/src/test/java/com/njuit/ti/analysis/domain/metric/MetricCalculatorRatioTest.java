package com.njuit.ti.analysis.domain.metric;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.4.7：MET-03 AI 协同岗位占比（PP 差值）与 {@code is_ai_related} 三态。
 *
 * <p>两条口径是本用例的主要防线，改动前请先看这里为什么这样断言：</p>
 * <ul>
 *   <li><b>PP 是百分点差值，不是增长率</b>（spec :91「两个占比直接相减」、MET-03 :354）。
 *       34.7% − 28.5% = <b>6.2 PP</b>；若误用增长率口径会得 (34.7−28.5)/28.5×100 = 21.75%，
 *       两者在界面上都写成「+6.2%」时看不出差别，但决策含义完全不同。</li>
 *   <li><b>{@code is_ai_related} 是三态 1/0/NULL，不是布尔</b>（D-35、db-design §964）。
 *       分子只数 1，分母只数已判定（{@code IS NOT NULL}），NULL 既不进分子也不进分母、
 *       单独作为「未判定数」返回。把 NULL 当 0 并入分母会压低占比、当 1 并入分子会抬高占比，
 *       两种错法都不会报错，只会让看板安静地说错话（BI-12、DC-07）。</li>
 * </ul>
 *
 * <p>「判定完成率不足即不可计算」<b>本批不设阈值门禁</b>（2026-11-30 人类裁决）：上游
 * （spec BI-12）只要求「样本不足须显式不可计算」，未给数值门槛，领域层不自创产品参数。
 * 因此占比只在<b>已判定数为 0</b>时不可计算；未判定数照样单列，由使用方决定如何提示。</p>
 */
@DisplayName("2.4.7 比例类指标（REQ-39 · AC-47 · D-35/BI-12）")
class MetricCalculatorRatioTest {

    private final MetricCalculator calculator = new MetricCalculator();

    @Nested
    @DisplayName("MET-03 AI 协同岗位占比：PP 是差值不是增长率（spec :354、AC-47）")
    class AiRatioPp {

        /**
         * AC-47 原始数据：当期 AI 协同 347 个 / 当期岗位需求 1000 个 = 34.7%；
         * 去年同期 285 / 1000 = 28.5%。PP = 34.7 − 28.5 = 6.2。
         *
         * <p>去年同期也给「分子 / 已判定数」而不是一个算好的 28.5：占比是派生值（DC-08），
         * 让调用方预先算一遍等于把同一口径实现两次，两处一旦漂移就再也对不上（BI-11）。</p>
         */
        private final MetricCalculator.AiRatioCounts ac47 =
                new MetricCalculator.AiRatioCounts(347, 1_000, 0, 285, 1_000);

        @Test
        @DisplayName("占比 34.7%，PP 差值 6.2，deltaType=PP")
        void ratioAndPp() {
            MetricValue value = calculator.calcAiPositionRatio(ac47);

            assertThat(value.value()).isEqualTo(34.7);
            assertThat(value.delta()).isEqualTo(6.2);
            assertThat(value.deltaType()).isEqualTo(DeltaType.PP);
            assertThat(value.reason()).isNull();
            assertThat(value.calculatorVersion()).isNotBlank();
        }

        @Test
        @DisplayName("不是百分比增长率：按增长率会得 21.75%，本实现必须给 6.2")
        void ppIsNotGrowthRate() {
            MetricValue value = calculator.calcAiPositionRatio(ac47);

            // (34.7 − 28.5) / 28.5 × 100 = 21.752...，是「相对增长」而不是「百分点差」
            assertThat(value.delta()).isNotEqualTo(21.75);
            assertThat(value.delta()).isEqualTo(6.2);
            assertThat(value.deltaType()).isEqualTo(DeltaType.PP);
        }

        @Test
        @DisplayName("占比下降时 PP 为负：30.0 − 40.0 = −10.0")
        void negativePp() {
            MetricValue value = calculator.calcAiPositionRatio(
                    new MetricCalculator.AiRatioCounts(300, 1_000, 0, 400, 1_000));

            assertThat(value.value()).isEqualTo(30.0);
            assertThat(value.delta()).isEqualTo(-10.0);
            assertThat(value.deltaType()).isEqualTo(DeltaType.PP);
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("占比持平 → delta=0.0，不是 null（「没变化」≠「算不出」）")
        void flatRatioGivesZero() {
            MetricValue value = calculator.calcAiPositionRatio(
                    new MetricCalculator.AiRatioCounts(347, 1_000, 0, 347, 1_000));

            assertThat(value.delta()).isEqualTo(0.0);
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("去年同期无已判定岗位 → 当期占比照算，PP 不可算（BI-12）")
        void zeroBaseJudgedMakesPpUncomputable() {
            MetricValue value = calculator.calcAiPositionRatio(
                    new MetricCalculator.AiRatioCounts(347, 1_000, 0, 0, 0));

            // 今年的占比是可算的真实值，缺的只是「与去年之差」的基数，不能把整条指标置空
            assertThat(value.value()).isEqualTo(34.7);
            assertThat(value.delta()).isNull();
            assertThat(value.deltaType()).isEqualTo(DeltaType.PP);
            assertThat(value.reason()).isEqualTo("基数为0");
        }
    }

    @Nested
    @DisplayName("is_ai_related 三态：1 进分子、0 只进分母、NULL 两不进（D-35、db-design §964）")
    class ThreeState {

        /**
         * 手写 SQL 期望值（与计算函数互不引用）：
         * <pre>
         * SELECT SUM(is_ai_related = 1)       AS ai,          -- 280
         *        SUM(is_ai_related IS NOT NULL) AS judged,     -- 700
         *        SUM(is_ai_related IS NULL)     AS undetermined -- 300
         * FROM v_post_for_analysis WHERE stat_month BETWEEN '2026-07' AND '2026-09';
         * -- 去年同期：ai=240、judged=800
         * </pre>
         * 300 条未判定不在上面的分子/分母里出现，这是本组用例要钉住的。
         */
        private final MetricCalculator.AiRatioCounts withNulls =
                new MetricCalculator.AiRatioCounts(280, 700, 300, 240, 800);

        @Test
        @DisplayName("占比分母是已判定数 700：280/700 = 40.0%，不是 280/1000 = 28.0%")
        void nullExcludedFromDenominator() {
            MetricValue value = calculator.calcAiPositionRatio(withNulls);

            assertThat(value.value()).isEqualTo(40.0);
            // 若把 NULL 当「否」并入分母 → 28.0；当「是」并入分子 → 58.0。两种错法都不是 40.0
            assertThat(value.value()).isNotEqualTo(28.0);
            assertThat(value.value()).isNotEqualTo(58.0);
        }

        @Test
        @DisplayName("PP 也用已判定数算：40.0 − 30.0 = 10.0")
        void ppAlsoExcludesNull() {
            MetricValue value = calculator.calcAiPositionRatio(withNulls);

            assertThat(value.delta()).isEqualTo(10.0);
            assertThat(value.deltaType()).isEqualTo(DeltaType.PP);
        }

        @Test
        @DisplayName("未判定数单列：300 个，与占比结果互不吞并")
        void undeterminedIsReportedSeparately() {
            MetricValue value = calculator.calcAiUndetermined(withNulls);

            assertThat(value.value()).isEqualTo(300.0);
            assertThat(value.delta()).isNull();
            assertThat(value.deltaType()).isNull();
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("未判定数为 0 → value=0.0，是真实值不是「不可计算」")
        void zeroUndeterminedIsARealZero() {
            MetricValue value = calculator.calcAiUndetermined(
                    new MetricCalculator.AiRatioCounts(347, 1_000, 0, 285, 1_000));

            assertThat(value.value()).isEqualTo(0.0);
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("全部未判定 → 占比不可计算（value=null + reason），不输出 0%")
        void allUndeterminedMakesRatioUncomputable() {
            MetricValue value = calculator.calcAiPositionRatio(
                    new MetricCalculator.AiRatioCounts(0, 0, 1_000, 285, 1_000));

            assertThat(value.value()).isNull();
            assertThat(value.delta()).isNull();
            assertThat(value.deltaType()).isEqualTo(DeltaType.PP);
            // 与「去年同期基数 0」区分：原因是今年没有已判定样本，不是缺基数
            assertThat(value.reason()).isNotBlank();
            assertThat(value.reason()).isNotEqualTo("基数为0");
        }
    }

    @Nested
    @DisplayName("输入边界：聚合值来自 SQL，逻辑上不可能的组合说明写错了")
    class InputBoundary {

        @Test
        @DisplayName("聚合值为 null → IAE（业务数据缺失不抛 NPE）")
        void nullCountsRejected() {
            assertThatThrownBy(() -> calculator.calcAiPositionRatio(null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> calculator.calcAiUndetermined(null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> calculator.calcSkillTagCount(null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> calculator.calcSkillTagAddedYearly(null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> calculator.calcSkillShortage(null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("负数 → IAE（COUNT 不可能为负）")
        void negativeRejected() {
            assertThatThrownBy(() -> new MetricCalculator.AiRatioCounts(-1, 0, 0, 0, 0))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new MetricCalculator.AiRatioCounts(0, 0, -1, 0, 0))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new MetricCalculator.AiRatioCounts(0, 0, 0, 0, -1))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new MetricCalculator.SkillTagCounts(-1, 0, 0, 0))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new MetricCalculator.SkillTagCounts(0, 0, 0, -1))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("分子大于分母 → IAE（说明分子把 NULL 算进去了，或分母漏了已判定）")
        void aiCountExceedingJudgedRejected() {
            assertThatThrownBy(() -> new MetricCalculator.AiRatioCounts(1_001, 1_000, 0, 0, 0))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new MetricCalculator.AiRatioCounts(0, 0, 0, 801, 800))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("纯函数：同一输入两次结果相同")
        void pureCalculation() {
            MetricCalculator.AiRatioCounts counts =
                    new MetricCalculator.AiRatioCounts(280, 700, 300, 240, 800);

            assertThat(calculator.calcAiPositionRatio(counts))
                    .isEqualTo(calculator.calcAiPositionRatio(counts));
            assertThat(calculator.calcAiUndetermined(counts))
                    .isEqualTo(calculator.calcAiUndetermined(counts));
        }
    }

    @Nested
    @DisplayName("MET-02 去重后技能标签数量（AC-46、REQ-38、OI-14）")
    class SkillTagCount {

        /**
         * 手写 SQL 期望值（与计算函数互不引用）：
         * <pre>
         * SELECT COUNT(*) FROM skill_tag
         *  WHERE tag_type = '外部技能标签' AND is_deleted = 0;          -- 326
         * -- 上季度 308；去年同期 281
         * SELECT COUNT(*) FROM skill_tag
         *  WHERE tag_type = '外部技能标签' AND is_deleted = 0
         *    AND mapped_to_id IS NULL;                                 -- 40
         * </pre>
         *
         * <p>「去重」由 {@code uk_tag_name_norm (name_norm, is_deleted)} 保证（db-design §5.1），
         * 一行就是一个词，所以计数用 {@code COUNT(*)} 而不是 {@code COUNT(DISTINCT name)}——
         * 再套一层 DISTINCT 只会让 SQL 变慢，不会让结果更对。</p>
         *
         * <p>总数只数<b>外部</b>标签：AC-46 的 326 是「外部技能标签 326 个，其中 40 个未映射」，
         * 课程技能标签本身就是映射目标，混进来会让「未映射占比」失去意义（OI-14 的裁决也正是
         * 「按外部标签去重数执行」）。</p>
         */
        private final MetricCalculator.SkillTagCounts ac46 =
                new MetricCalculator.SkillTagCounts(326, 308, 281, 40);

        @Test
        @DisplayName("总数 326，季度新增 = 326 − 308 = 18，deltaType=CHAIN")
        void totalWithQuarterAdded() {
            MetricValue value = calculator.calcSkillTagCount(ac46);

            assertThat(value.value()).isEqualTo(326.0);
            assertThat(value.delta()).isEqualTo(18.0);
            assertThat(value.deltaType()).isEqualTo(DeltaType.CHAIN);
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("年度新增 = 326 − 281 = 45，deltaType=YOY")
        void yearlyAdded() {
            MetricValue value = calculator.calcSkillTagAddedYearly(ac46);

            assertThat(value.value()).isEqualTo(326.0);
            assertThat(value.delta()).isEqualTo(45.0);
            assertThat(value.deltaType()).isEqualTo(DeltaType.YOY);
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("紧缺数 40 = 未映射到任何课程标签的外部标签数，无变化口径")
        void shortageCount() {
            MetricValue value = calculator.calcSkillShortage(ac46);

            assertThat(value.value()).isEqualTo(40.0);
            assertThat(value.delta()).isNull();
            assertThat(value.deltaType()).isNull();
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("紧缺为 0 → 0.0，是真实值不是「不可计算」")
        void zeroShortageIsARealZero() {
            MetricValue value = calculator.calcSkillShortage(
                    new MetricCalculator.SkillTagCounts(326, 308, 281, 0));

            assertThat(value.value()).isEqualTo(0.0);
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("上季度 0 个标签 → 季度新增 = 326（绝对增量不以基数为分母）")
        void zeroPreviousQuarterKeepsAbsoluteDelta() {
            MetricValue value = calculator.calcSkillTagCount(
                    new MetricCalculator.SkillTagCounts(326, 0, 281, 40));

            assertThat(value.value()).isEqualTo(326.0);
            assertThat(value.delta()).isEqualTo(326.0);
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("标签被合并/删除时增量为负：326 − 340 = −14")
        void shrinkingTagsGiveNegativeDelta() {
            MetricValue value = calculator.calcSkillTagCount(
                    new MetricCalculator.SkillTagCounts(326, 340, 281, 40));

            assertThat(value.delta()).isEqualTo(-14.0);
            assertThat(value.reason()).isNull();
        }

        @Test
        @DisplayName("未映射数大于标签总数 → IAE（未映射者必然属于外部标签）")
        void shortageExceedingTotalRejected() {
            assertThatThrownBy(() -> new MetricCalculator.SkillTagCounts(326, 308, 281, 327))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

}
