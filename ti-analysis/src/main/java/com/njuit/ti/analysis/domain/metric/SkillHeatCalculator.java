package com.njuit.ti.analysis.domain.metric;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 技能热度计算器（tasks 2.4.12 · REQ-43 · AC-50 · spec MET-07 · OI-11）。
 *
 * <p><b>热度不是一个「原始值加权和」</b>。三项的量纲根本不同：频次是次数（量级上千）、
 * 薪资溢价是金额（量级上千元）、增速是百分比（量级几十）。直接相加会让频次一项独吞权重，
 * 而界面上仍显示 0–100，看不出算错——这正是 2.4.11 判据要验的第一件事。故先归一、再加权。</p>
 *
 * <p><b>归一化取 Max 归一</b>（{@code x / max}，tasks P-24）：OI-11 原文是「三项权重的取值与
 * <b>归一方式</b>」都待定义，spec 只给「进度条满分 100」，两种公式都能算，故本类把口径固定下来并在
 * 用例里钉死。不取 Min-Max 的理由：候选集里最小值通常极小（长尾技能），
 * {@code (x−min)/(max−min)} 会把几乎所有技能挤到接近满分的高位，区分度反而丢失；而且
 * {@code max = min}（只有一个技能或全部同值）时分母为 0，需要额外分支。Max 归一单调保序、
 * 不依赖最小值，最大值那项恒为该维满分，含义直观。</p>
 *
 * <p><b>负值处理</b>：增速可以为负（技能在衰退）。{@code max > 0} 时负值得到负的归一值，
 * 加权后自然拉低总分；{@code max <= 0}（全为 0 或全为负）时该维一律归 0——若除以负的 max
 * 会让「越衰退分越高」，排序整体反转。最终分再夹到 {@code [0, 100]}，与「满分基准 100」一致。</p>
 *
 * <p><b>权重是建议值，不是已定口径</b>：spec :811 的 50/30/20 是逾期兜底建议，plan :1353 明确
 * 「默认 50/30/20 为建议值，非验收基准」。故 {@link WeightConfig} 带 {@code confirmed} 标志，
 * 未确认时结果原样带出，界面可标「参数未确认」——不能让建议值算出的名次看起来像已定口径。</p>
 *
 * <p><b>本类不读库</b>：权重由调用方从 {@code sys_param} 读出后注入（domain 层不依赖 Mapper），
 * 与 {@code NormalizeMatcher} 的候选注入是同一手法。</p>
 */
public final class SkillHeatCalculator {

    /** 热度口径版本（BI-11）。热度分不落库（DC-08），但版本要随结果带出。 */
    public static final String CALCULATOR_VERSION = "v1";

    /** 三项构成名称，界面上「展开查看」时逐行显示。 */
    private static final String COMPONENT_FREQUENCY = "需求频次";
    private static final String COMPONENT_SALARY = "薪资溢价";
    private static final String COMPONENT_GROWTH = "需求增速";

    /**
     * 一个技能的三个原始维度。
     *
     * @param name          技能名（非空——热度榜没有无名条目）
     * @param frequency     当期岗位中该技能关键词出现次数
     * @param salaryPremium 要求该技能的岗位平均薪资相对其他技能岗位的溢价幅度
     * @param growth        该技能岗位需求同比增速（百分比，可为负）
     */
    public record SkillMetric(String name, long frequency, double salaryPremium, double growth) {

        public SkillMetric {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("技能名不能为空");
            }
            if (frequency < 0) {
                throw new IllegalArgumentException("需求频次不能为负: " + frequency);
            }
        }
    }

    /**
     * 三项权重配置（OI-11）。
     *
     * <p><b>和必须为 1</b>：三项加权和再乘 100 才等于「满分 100」。若允许和不为 1，
     * 满分就不再是 100，而调用方看到的永远是 0–100 的数字，错得毫无痕迹。</p>
     *
     * @param frequency     频次项权重
     * @param salaryPremium 薪资溢价项权重
     * @param growth        增速项权重
     * @param confirmed     是否已被业务方确认；{@code false} 表示仍是建议值
     */
    public record WeightConfig(double frequency, double salaryPremium, double growth, boolean confirmed) {

        /** 权重和允许的浮点容差：0.5+0.2+0.3 在 double 里未必精确等于 1。 */
        private static final double SUM_TOLERANCE = 1e-6;

        public WeightConfig {
            requireNonNegative(frequency, "频次项权重");
            requireNonNegative(salaryPremium, "薪资溢价项权重");
            requireNonNegative(growth, "增速项权重");
            double sum = frequency + salaryPremium + growth;
            if (Math.abs(sum - 1.0) > SUM_TOLERANCE) {
                throw new IllegalArgumentException(
                        "三项权重之和必须为 1（当前 " + sum + "）：否则满分不再是 100");
            }
        }

        /**
         * spec :811 的逾期兜底建议值：频次 50% / 增速 30% / 薪资溢价 20%。
         *
         * <p>注意顺序——spec 那一行的写法是「频次 50% / 增速 30% / 薪资溢价 20%」，与
         * MET-07 表里「频次 / 薪资溢价 / 增速」的排列不同，照抄容易把 30 与 20 对调。</p>
         */
        public static WeightConfig suggested() {
            return new WeightConfig(0.5, 0.2, 0.3, false);
        }
    }

    /**
     * 单项贡献（AC-50「三项构成可展开查看」）。
     *
     * @param component  构成名称（需求频次 / 薪资溢价 / 需求增速）
     * @param raw        原始值，界面可直接显示「1200 次 / 3000 元 / 40%」
     * @param normalized 归一值，{@code [0,1]`（负增速可为负）
     * @param weight     该项权重
     * @param points     该项贡献分 = 归一值 × 权重 × 100
     */
    public record Contribution(String component, double raw, double normalized, double weight, double points) {
    }

    /**
     * 单个技能的热度结果。
     *
     * @param name          技能名
     * @param score         热度分，{@code [0,100]}
     * @param rank          名次，从 1 开始
     * @param contributions 三项构成，可展开查看
     */
    public record SkillHeat(String name, double score, int rank, List<Contribution> contributions) {

        public SkillHeat {
            contributions = List.copyOf(contributions);
        }
    }

    /**
     * 一次计算的完整结果。
     *
     * @param items             按得分降序（同分按名称升序）的条目
     * @param weights           本次使用的权重；{@code confirmed=false} 表示是建议值
     * @param calculatorVersion 口径版本
     */
    public record SkillHeatResult(List<SkillHeat> items, WeightConfig weights, String calculatorVersion) {

        public SkillHeatResult {
            items = List.copyOf(items);
        }
    }

    /**
     * 用建议权重（50/30/20，未确认）计算热度。
     *
     * @see #calc(List, WeightConfig)
     */
    public SkillHeatResult calc(List<SkillMetric> metrics) {
        return calc(metrics, WeightConfig.suggested());
    }

    /**
     * 计算热度分与名次。
     *
     * @param metrics 候选技能，空列表返回空结果（没有技能是合法状态，不是错误）
     * @param weights 三项权重，由调用方从 {@code sys_param} 注入
     */
    public SkillHeatResult calc(List<SkillMetric> metrics, WeightConfig weights) {
        if (metrics == null) {
            throw new IllegalArgumentException("技能候选列表不能为空");
        }
        if (weights == null) {
            throw new IllegalArgumentException("权重配置不能为空");
        }
        for (SkillMetric metric : metrics) {
            if (metric == null) {
                throw new IllegalArgumentException("技能候选中不能有 null 元素");
            }
        }
        if (metrics.isEmpty()) {
            return new SkillHeatResult(List.of(), weights, CALCULATOR_VERSION);
        }

        double maxFrequency = maxOf(metrics, SkillMetric::frequency);
        double maxSalary = maxOf(metrics, SkillMetric::salaryPremium);
        double maxGrowth = maxOf(metrics, SkillMetric::growth);

        List<Scored> scored = new ArrayList<>(metrics.size());
        for (SkillMetric metric : metrics) {
            double f = normalize(metric.frequency(), maxFrequency);
            double s = normalize(metric.salaryPremium(), maxSalary);
            double g = normalize(metric.growth(), maxGrowth);

            double fPoints = round2(f * weights.frequency() * 100);
            double sPoints = round2(s * weights.salaryPremium() * 100);
            double gPoints = round2(g * weights.growth() * 100);
            double rawTotal = fPoints + sPoints + gPoints;

            List<Contribution> contributions = List.of(
                    new Contribution(COMPONENT_FREQUENCY, metric.frequency(), round4(f),
                            weights.frequency(), fPoints),
                    new Contribution(COMPONENT_SALARY, metric.salaryPremium(), round4(s),
                            weights.salaryPremium(), sPoints),
                    new Contribution(COMPONENT_GROWTH, metric.growth(), round4(g),
                            weights.growth(), gPoints));

            scored.add(new Scored(metric.name(), round2(clamp(rawTotal)), contributions));
        }

        scored.sort(Comparator.comparingDouble(Scored::score).reversed()
                .thenComparing(Scored::name));

        List<SkillHeat> items = new ArrayList<>(scored.size());
        for (int i = 0; i < scored.size(); i++) {
            Scored s = scored.get(i);
            items.add(new SkillHeat(s.name(), s.score(), i + 1, s.contributions()));
        }
        return new SkillHeatResult(items, weights, CALCULATOR_VERSION);
    }

    /**
     * Max 归一：{@code value / max}。
     *
     * <p>{@code max <= 0} 时一律归 0：全为 0 时本来无贡献；全为负时若除以负的 max，
     * 「衰退最多」反而得 1，排序整体反转——这比丢一维信息更糟。</p>
     */
    private static double normalize(double value, double max) {
        return max > 0 ? value / max : 0.0;
    }

    private static double maxOf(List<SkillMetric> metrics, java.util.function.ToDoubleFunction<SkillMetric> getter) {
        double max = Double.NEGATIVE_INFINITY;
        for (SkillMetric metric : metrics) {
            max = Math.max(max, getter.applyAsDouble(metric));
        }
        return max;
    }

    /** 夹到 {@code [0,100]}：负增速可能把总分压到 0 以下，但「满分基准 100」要求下界为 0。 */
    private static double clamp(double value) {
        return Math.max(0.0, Math.min(100.0, value));
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    /** 归一值保留四位：两位会让 0.3333 与 0.3334 无法区分，进而让贡献分行看不出来源。 */
    private static double round4(double value) {
        return Math.round(value * 10_000.0) / 10_000.0;
    }

    private static void requireNonNegative(double value, String what) {
        if (value < 0) {
            throw new IllegalArgumentException(what + "不能为负: " + value);
        }
    }

    /** 排序用的中间态：名次在排序后按位置赋予，避免先赋名次再排序导致名次错乱。 */
    private record Scored(String name, double score, List<Contribution> contributions) {
    }
}
