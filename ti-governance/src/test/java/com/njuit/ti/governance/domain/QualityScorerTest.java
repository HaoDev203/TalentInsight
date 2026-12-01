package com.njuit.ti.governance.domain;

import com.njuit.ti.governance.domain.QualityScorer.DimensionScore;
import com.njuit.ti.governance.domain.QualityScorer.QualityCounts;
import com.njuit.ti.governance.domain.QualityScorer.QualityDimension;
import com.njuit.ti.governance.domain.QualityScorer.QualityReport;
import com.njuit.ti.governance.domain.QualityScorer.QualityWeight;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.4.15：数据质量评分（spec REQ-08、AC-11、BI-12）。
 *
 * <p>口径（2026-11-30 人类裁决，记录于 tasks §0.1 P-26）：
 * <ul>
 *   <li>三要素共用**一个分母**：参与质检的记录数；</li>
 *   <li>每个分子是「存在该类问题的**不同记录数**」（同一记录多个字段缺失只计 1），
 *       与 3.2.7「下钻结果条数与分子一致」自洽；</li>
 *   <li>要素得分 =（1 − 分子 ÷ 分母）× 100，即「合格率」，越高越好；</li>
 *   <li>权重**不给默认值**：未配置时三要素照算，但综合分为 {@code null} +「权重未配置」——
 *       不拿 1/3 之类的编造值冒充口径；</li>
 *   <li>任一分母为 0 → 该要素 {@code score=null} +「基数为0」，综合分 {@code null} 并点名缺哪个（BI-12）。</li>
 * </ul>
 */
@DisplayName("2.4.15 数据质量评分（REQ-08 · AC-11 · BI-12）")
class QualityScorerTest {

    private static final QualityScorer SCORER = new QualityScorer();
    private static final QualityWeight WEIGHT = weight(0.5, 0.3, 0.2);

    @Nested
    @DisplayName("三要素可分解解释（AC-11）")
    class Decomposable {

        @Test
        @DisplayName("三要素各自得分与分母可见：95.0 / 90.0 / 98.0，分母同为 100")
        void dimensionsAreVisible() {
            QualityReport report = SCORER.score(counts(100, 5, 10, 2), WEIGHT);

            assertThat(report.dimension(QualityDimension.COMPLETENESS).score()).isEqualTo(95.0);
            assertThat(report.dimension(QualityDimension.DUPLICATE).score()).isEqualTo(90.0);
            assertThat(report.dimension(QualityDimension.ANOMALY).score()).isEqualTo(98.0);
            assertThat(report.dimensions())
                    .extracting(DimensionScore::denominator)
                    .containsOnly(100);
        }

        @Test
        @DisplayName("综合分 = 按外置权重加权：0.5×95 + 0.3×90 + 0.2×98 = 94.1")
        void totalIsWeighted() {
            assertThat(SCORER.score(counts(100, 5, 10, 2), WEIGHT).total()).isEqualTo(94.1);
        }

        @Test
        @DisplayName("分子即下钻条数：缺失 5 条 → 完整性分子 5（3.2.7 对拍口径）")
        void numeratorIsDrillDownCount() {
            QualityReport report = SCORER.score(counts(100, 5, 10, 2), WEIGHT);

            assertThat(report.dimension(QualityDimension.COMPLETENESS).numerator()).isEqualTo(5);
            assertThat(report.dimension(QualityDimension.DUPLICATE).numerator()).isEqualTo(10);
            assertThat(report.dimension(QualityDimension.ANOMALY).numerator()).isEqualTo(2);
        }

        @Test
        @DisplayName("三要素顺序固定，便于界面逐项渲染")
        void dimensionOrderIsStable() {
            assertThat(SCORER.score(counts(100, 1, 1, 1), WEIGHT).dimensions())
                    .extracting(DimensionScore::dimension)
                    .containsExactly(QualityDimension.COMPLETENESS,
                            QualityDimension.DUPLICATE,
                            QualityDimension.ANOMALY);
        }
    }

    @Nested
    @DisplayName("边界值不伪装成 0（BI-12）")
    class Boundaries {

        @Test
        @DisplayName("全部合格 → 三要素与总分均为 100.0")
        void allClean() {
            QualityReport report = SCORER.score(counts(100, 0, 0, 0), WEIGHT);

            assertThat(report.dimensions()).extracting(DimensionScore::score).containsOnly(100.0);
            assertThat(report.total()).isEqualTo(100.0);
        }

        @Test
        @DisplayName("全部有问题 → 真实 0.0（可计算，不是「不可计算」）")
        void allBad() {
            QualityReport report = SCORER.score(counts(100, 100, 100, 100), WEIGHT);

            assertThat(report.dimensions()).extracting(DimensionScore::score).containsOnly(0.0);
            assertThat(report.total()).isEqualTo(0.0);
            assertThat(report.computable()).isTrue();
        }

        @Test
        @DisplayName("重复问题无记录归属（record_id 为空）→ 重复度 100.0")
        void duplicateIssuesWithoutRecordStillCount() {
            QualityReport report = SCORER.score(counts(100, 0, 0, 0), WEIGHT);

            assertThat(report.dimension(QualityDimension.DUPLICATE).score()).isEqualTo(100.0);
        }

        @Test
        @DisplayName("分母为 0 → 该要素 score 为 null（不是 0.0），总分为 null 并点名")
        void zeroDenominatorIsNullNotZero() {
            QualityReport report = SCORER.score(counts(0, 0, 0, 0), WEIGHT);

            assertThat(report.dimension(QualityDimension.COMPLETENESS).score()).isNull();
            assertThat(report.dimension(QualityDimension.COMPLETENESS).reason()).isEqualTo("基数为0");
            assertThat(report.total()).isNull();
            assertThat(report.computable()).isFalse();
            assertThat(report.reason()).isEqualTo("完整度、重复度、异常度不可计算");
        }

        @Test
        @DisplayName("要素得分为 0 与不可计算必须可区分")
        void zeroIsDistinctFromUncomputable() {
            QualityReport zero = SCORER.score(counts(10, 10, 0, 0), WEIGHT);
            QualityReport uncomputable = SCORER.score(counts(0, 0, 0, 0), WEIGHT);

            assertThat(zero.dimension(QualityDimension.COMPLETENESS).score()).isEqualTo(0.0);
            assertThat(uncomputable.dimension(QualityDimension.COMPLETENESS).score()).isNull();
        }

        @Test
        @DisplayName("得分保留一位小数、四舍五入：1/3 问题 → 66.7")
        void scoreRoundedToOneDecimal() {
            assertThat(SCORER.score(counts(3, 1, 0, 0), WEIGHT)
                    .dimension(QualityDimension.COMPLETENESS).score()).isEqualTo(66.7);
        }
    }

    @Nested
    @DisplayName("权重外置且不给默认值")
    class Weights {

        @Test
        @DisplayName("未配置权重 → 三要素照算，综合分 null +「权重未配置」")
        void missingWeightMakesTotalUncomputable() {
            QualityReport report = SCORER.score(counts(100, 5, 10, 2), null);

            assertThat(report.dimensions()).extracting(DimensionScore::score)
                    .containsExactly(95.0, 90.0, 98.0);
            assertThat(report.total()).isNull();
            assertThat(report.reason()).isEqualTo("权重未配置");
        }

        @Test
        @DisplayName("本类不提供建议权重：只有调用方注入这一条路径（防止编造口径）")
        void noSuggestedWeights() {
            assertThat(QualityWeight.class.getMethods())
                    .extracting(m -> m.getName())
                    .doesNotContain("suggested");
        }

        @Test
        @DisplayName("单要素权重 1.0 → 综合分等于该要素得分")
        void singleDimensionWeight() {
            assertThat(SCORER.score(counts(100, 5, 10, 2), weight(0.0, 0.0, 1.0)).total())
                    .isEqualTo(98.0);
        }

        @Test
        @DisplayName("权重之和不为 1 → IAE")
        void weightsMustSumToOne() {
            assertThatThrownBy(() -> weight(0.5, 0.3, 0.3))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("权重越界（负数或大于 1）→ IAE")
        void weightOutOfRange() {
            assertThatThrownBy(() -> weight(-0.1, 1.1, 0.0))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> weight(1.2, -0.1, -0.1))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("入参防御")
    class Inputs {

        @Test
        @DisplayName("某个分子大于分母 → IAE（抓漏算与重复计数）")
        void numeratorCannotExceedDenominator() {
            assertThatThrownBy(() -> counts(10, 11, 0, 0))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("负数计数 → IAE")
        void negativeCounts() {
            assertThatThrownBy(() -> counts(-1, 0, 0, 0))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> counts(10, -1, 0, 0))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("计数对象为 null → IAE")
        void nullCounts() {
            assertThatThrownBy(() -> SCORER.score(null, WEIGHT))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    private static QualityCounts counts(int inspected, int missing, int duplicate, int anomaly) {
        return new QualityCounts(inspected, missing, duplicate, anomaly);
    }

    private static QualityWeight weight(double completeness, double duplicate, double anomaly) {
        return new QualityWeight(completeness, duplicate, anomaly);
    }
}
