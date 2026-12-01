package com.njuit.ti.analysis.domain.metric;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 指标口径目录（tasks 4.4.10；plan 6.2 `GET /analysis/metric-catalog`、BI-11、db-design DB-CUT-04）。
 *
 * <p><b>这是编译期常量，不是表。</b>`metric_catalog` 表已于 db-design v0.10 裁撤
 * （DB-CUT-04）：9 个指标是封闭集合，口径版本来自代码；把它落成表只会产生「代码里改了口径、
 * 表里还是旧版本」这类不一致，而两份事实里没有哪一份更权威。
 *
 * <p><b>为什么放在 `ti-analysis` 而不是 plan 2.6 说的 `ti-common`。</b>目录的每一行都要带
 * MET-07 的三项权重默认值，而那三个默认值只存在于 {@link SkillHeatCalculator.WeightConfig}——
 * 它在 analysis 的 domain 层。挪目录去 `ti-common` 只有两条路：把 `MetricCode` 与
 * `WeightConfig` 一起上移（牵动 arch-test 的依赖门禁），或者在 `ti-common` 里再抄一份
 * 0.5/0.2/0.3（同一口径两处实现，正是 BI-11 禁止的）。已登记为偏差（tasks P-63）。
 *
 * <p><b>`isConfirmed` 的口径。</b>plan 6.2 原文「由 `sys_param` 推导」；`ti_analysis` 未获
 * `sys_param` 授权（见 `V2__grants_and_views.sql`），跨服务读要等 5.x 的 Feign 装配。
 * 当前取值直接来自 spec 4.3.3 指标表的「待定参数」列——**那一列本身就是权威依据**：
 * 有「待定」项的指标为 `false`，无待定项的为 `true`。`sys_param` 接通后这张表改为从配置读，
 * 语义（「该指标的口径参数是否已确认」）不变。
 *
 * <p><b>本类不参与计算。</b>它只回答「这个数用的是哪版口径、参数默认值是多少」，
 * 任何取数与派生都在 {@link MetricCalculator} 与各 Service。
 */
public final class MetricCatalog {

    /** 统一口径版本（BI-11：一处定义，看板与报告同源）。 */
    public static final String VERSION = MetricCalculator.CALCULATOR_VERSION;

    /**
     * 一条口径。
     *
     * @param metricCode  对外编码 `MET-xx`
     * @param name        spec 4.3.3 指标表的「指标」列原文
     * @param version     口径版本；改算法必须同时改版本，否则历史报告无法追溯当时口径（REQ-32）
     * @param params      参数默认值：**只列有值且已定的参数**，空 Map 表示该指标无需参数
     * @param isConfirmed 该指标的口径参数是否已确认（见类注释）
     */
    public record Entry(String metricCode, String name, String version,
                        Map<String, String> params, boolean isConfirmed) {

        public Entry {
            params = params == null ? Map.of() : Map.copyOf(params);
        }
    }

    /**
     * MET-07 的三项权重默认值：取 {@link SkillHeatCalculator.WeightConfig#suggested()}，
     * 不在这里重写 0.5/0.2/0.3 —— 权重只有一个出处，改默认值只改那一处。
     */
    private static final SkillHeatCalculator.WeightConfig HEAT_WEIGHTS =
            SkillHeatCalculator.WeightConfig.suggested();

    private static final List<Entry> ENTRIES = List.of(
            new Entry("MET-01", "去重后岗位数量", VERSION, Map.of(), true),
            // 「计数对象（外部标签去重 vs 已映射标签）」待定，OI-14
            new Entry("MET-02", "去重后技能标签数量", VERSION, Map.of(), false),
            new Entry("MET-03", "AI 协同岗位占比", VERSION, Map.of(), true),
            new Entry("MET-04", "去重后企业主体数量", VERSION, Map.of(), true),
            // 「有效职位」定义待定，OI-10
            new Entry("MET-06", "软件和信息技术产业趋势", VERSION, Map.of(), false),
            // 三项权重取值待定，OI-11；给建议值并标未确认，而不是留空让人猜
            new Entry("MET-07", "技能热度综合排序", VERSION,
                    Map.of("frequencyWeight", String.valueOf(HEAT_WEIGHTS.frequency()),
                            "salaryPremiumWeight", String.valueOf(HEAT_WEIGHTS.salaryPremium()),
                            "growthWeight", String.valueOf(HEAT_WEIGHTS.growth())),
                    false),
            // 「【本地】判定口径」待定，AS-05
            new Entry("MET-08", "区域岗位需求对比", VERSION, Map.of(), false),
            new Entry("MET-09", "岗位需求明细", VERSION, Map.of(), true),
            new Entry("MET-10", "数据覆盖与质量", VERSION, Map.of(), true));

    private MetricCatalog() {
    }

    /** 全部 9 项（不含已删除的 MET-05），顺序与 spec 4.3.3 指标表一致。 */
    public static List<Entry> entries() {
        return ENTRIES;
    }

    /**
     * 按对外编码取一条；查不到返回空（编码是否存在由调用方决定怎么表达）。
     */
    public static Optional<Entry> of(String metricCode) {
        if (metricCode == null) {
            return Optional.empty();
        }
        String trimmed = metricCode.trim();
        return ENTRIES.stream().filter(entry -> entry.metricCode().equalsIgnoreCase(trimmed)).findFirst();
    }
}
