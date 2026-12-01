package com.njuit.ti.governance.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * 数据质量评分（spec REQ-08 / AC-11 / BI-12；plan 3.4「{@code QualityScorer}」）。
 *
 * <p>三要素口径（2026-11-30 人类裁决，tasks §0.1 P-26）：
 * <ol>
 *   <li>**一个分母**：参与质检的记录数。三要素共用，不各自换分母——否则「完整度 90 与重复度 90」
 *       可能一个是在 100 条记录上算的、另一个是在 500 个字段上算的，两个 90 不可比；</li>
 *   <li>**分子是「存在该类问题的不同记录数」**：同一条记录 3 个字段缺失只计 1。这条同时约束了
 *       3.2.7「下钻结果条数与分子一致」——下钻列出的正是这批记录，若按问题条数计，
 *       下钻清单会重复出现同一记录；</li>
 *   <li>要素得分 =（1 − 分子 ÷ 分母）× 100，即**合格率**，越高越好、满分 100；</li>
 *   <li>**权重量不给默认值**：本类只有「调用方注入」一条路径，未配置时三要素照算、综合分为
 *       {@code null} +「权重未配置」。给一个 40/30/30 之类的建议值等于替业务定口径，
 *       而 spec 全文既无权重也无满分基准（对比 MET-07 明写「进度条满分基准 100」）；</li>
 *   <li>分母为 0 → 该要素 {@code score=null} +「基数为0」，综合分 {@code null} 并点名缺哪个要素。
 *       **不返回 0**：0 会被读成「一条都没合格」，与「没有可统计的对象」完全是两种排查方向（BI-12）。</li>
 * </ol>
 *
 * <p>评分不落库（DC-08、plan 3.4）：每次按当前数据与当前权重现算，因此本类是纯函数，
 * 不读 {@code sys_param}、不碰 {@code dq_issue}——取数由 3.2.8 {@code QualityScoreService} 负责，
 * 口径只在这里实现一次（BI-11）。
 *
 * <p>对应 tasks 2.4.15 / 2.4.16。
 */
public final class QualityScorer {

    /** 与 {@code MetricCalculator} / {@code CoverageCalculator} 同一文案：分母为空时不伪装成 0。 */
    private static final String REASON_ZERO_BASE = "基数为0";

    private static final String REASON_WEIGHT_MISSING = "权重未配置";

    private static final double HUNDRED = 100.0;

    /**
     * 计算三要素得分与综合分。
     *
     * @param counts 质检计数（分母 + 三个分子），不能为空
     * @param weight 三要素权重；{@code null} 表示未配置——综合分给 {@code null} 与原因，不编造默认值
     */
    public QualityReport score(QualityCounts counts, QualityWeight weight) {
        if (counts == null) {
            throw new IllegalArgumentException("质量计数不能为空");
        }
        int denominator = counts.inspectedRecords();
        List<DimensionScore> dimensions = List.of(
                dimension(QualityDimension.COMPLETENESS, counts.missingRecords(), denominator),
                dimension(QualityDimension.DUPLICATE, counts.duplicateRecords(), denominator),
                dimension(QualityDimension.ANOMALY, counts.anomalyRecords(), denominator));

        if (weight == null) {
            return new QualityReport(dimensions, null, REASON_WEIGHT_MISSING);
        }

        List<String> missing = new ArrayList<>();
        for (DimensionScore score : dimensions) {
            if (score.score() == null) {
                missing.add(score.dimension().code());
            }
        }
        if (!missing.isEmpty()) {
            return new QualityReport(dimensions, null, String.join("、", missing) + "不可计算");
        }

        // 用未四舍五入的合格率加权，最后只舍入一次：先各自舍入再相加会累积偏差（MET-03 的 PP 同款教训）
        double weighted = 0.0;
        for (DimensionScore score : dimensions) {
            weighted += weight.of(score.dimension()) * rawRate(score.numerator(), score.denominator());
        }
        return new QualityReport(dimensions, round1(weighted * HUNDRED), null);
    }

    private static DimensionScore dimension(QualityDimension dimension, int numerator, int denominator) {
        if (denominator == 0) {
            return new DimensionScore(dimension, numerator, 0, null, REASON_ZERO_BASE);
        }
        return new DimensionScore(dimension, numerator, denominator,
                round1(rawRate(numerator, denominator) * HUNDRED), null);
    }

    /** 合格率，0~1；调用前必须保证分母 &gt; 0。 */
    private static double rawRate(int numerator, int denominator) {
        return (double) (denominator - numerator) / denominator;
    }

    private static double round1(double value) {
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    /** 三要素（spec AC-11「完整度、重复度、异常度」；名称与 spec 一致，不为代码好读而另起译名）。 */
    public enum QualityDimension {

        COMPLETENESS("完整度"),
        DUPLICATE("重复度"),
        ANOMALY("异常度");

        private final String code;

        QualityDimension(String code) {
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    /**
     * 质检计数：一个分母 + 三个分子。
     *
     * <p>构造期校验分子 ≤ 分母：分子按「不同记录数」统计，一旦超过分母，说明取数时漏了去重
     * 或把问题条数当成了记录数——这两种错都会让得分虚低，且从结果上看不出来，只能在入口拦。
     */
    public record QualityCounts(int inspectedRecords, int missingRecords,
                                int duplicateRecords, int anomalyRecords) {

        public QualityCounts {
            if (inspectedRecords < 0) {
                throw new IllegalArgumentException("参与质检的记录数不能为负：" + inspectedRecords);
            }
            requireWithin(missingRecords, inspectedRecords, "缺失问题记录数");
            requireWithin(duplicateRecords, inspectedRecords, "重复问题记录数");
            requireWithin(anomalyRecords, inspectedRecords, "异常问题记录数");
        }

        private static void requireWithin(int numerator, int denominator, String label) {
            if (numerator < 0) {
                throw new IllegalArgumentException(label + "不能为负：" + numerator);
            }
            if (numerator > denominator) {
                throw new IllegalArgumentException(
                        label + "（" + numerator + "）不能超过参与质检的记录数（" + denominator
                                + "）：分子按去重记录数统计，超出说明未去重或误用问题条数");
            }
        }
    }

    /** 三要素权重，由调用方从 {@code sys_param} 读取后注入；和必须为 1，否则「满分 100」不成立。 */
    public record QualityWeight(double completeness, double duplicate, double anomaly) {

        private static final double EPSILON = 1e-6;

        public QualityWeight {
            requireUnit(completeness, "完整度权重");
            requireUnit(duplicate, "重复度权重");
            requireUnit(anomaly, "异常度权重");
            double sum = completeness + duplicate + anomaly;
            if (Math.abs(sum - 1.0) > EPSILON) {
                throw new IllegalArgumentException("三要素权重之和必须为 1，实际为 " + sum);
            }
        }

        private static void requireUnit(double value, String label) {
            if (value < 0.0 || value > 1.0) {
                throw new IllegalArgumentException(label + "必须在 0~1 之间，实际为 " + value);
            }
        }

        /** 按维度取权重，避免调用方在三个并列 double 上写 if/switch。 */
        public double of(QualityDimension dimension) {
            return switch (dimension) {
                case COMPLETENESS -> completeness;
                case DUPLICATE -> duplicate;
                case ANOMALY -> anomaly;
            };
        }
    }

    /**
     * 单一要素的得分。
     *
     * @param score  0~100 的合格率，一位小数；分母为 0 时为 {@code null}
     * @param reason 不可计算原因；可计算时为空
     */
    public record DimensionScore(QualityDimension dimension, int numerator, int denominator,
                                 Double score, String reason) {

        public DimensionScore {
            if (dimension == null) {
                throw new IllegalArgumentException("质量要素不能为空");
            }
            if (denominator < 0 || numerator < 0) {
                throw new IllegalArgumentException("质量计数不能为负");
            }
        }
    }

    /**
     * 评分结果。
     *
     * @param total  0~100 的综合分；权重未配置或任一要素不可计算时为 {@code null}
     * @param reason 综合分不可计算的原因；可计算时为空
     */
    public record QualityReport(List<DimensionScore> dimensions, Double total, String reason) {

        public QualityReport {
            dimensions = List.copyOf(dimensions);
        }

        /** 是否可计算（BI-12：不可计算时界面显示原因而非 0）。 */
        public boolean computable() {
            return total != null;
        }

        /** 按维度取要素得分，供界面逐项渲染与下钻。 */
        public DimensionScore dimension(QualityDimension dimension) {
            return dimensions.stream()
                    .filter(score -> score.dimension() == dimension)
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("结果中缺少要素：" + dimension.code()));
        }
    }
}
