package com.njuit.ti.analysis.domain.repository;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.PositionDetailRanker;
import com.njuit.ti.analysis.domain.metric.SkillHeatCalculator;
import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.enums.PositionCategory;

import java.util.List;
import java.util.Map;

/**
 * 指标取数端口（**只读**，读 `v_post_for_analysis` / `v_course_skill_coverage` 等视图；plan 4.1 规则 2）。
 *
 * <p>这一层只做一件事：**把某个指标的计算入参取回来**。占比、同比、极差、紧缺判定
 * 一律不在这里算——它们在 {@link MetricCalculator}（2.4.5~2.4.12 已落地，BI-11「口径唯一」）。
 * 若端口返回「已经算好的比率」，同一口径就有两处实现，改一处必漏另一处，
 * 而漏的那处只表现为「同一指标两个数」，评审时看不出是哪边错。
 *
 * <p>所以返回类型直接复用 {@code MetricCalculator} 的入参 record：类型对不上就编译不过，
 * 比口头约定「请传正确口径的数」可靠。
 *
 * <p>方法集按**界面要展示的九项指标**逐个反推（MET-01/02/03/04/06/07/08/09/10），
 * 每项一个方法；没有「通用 findXxx(Map 条件)」——那会让调用方用字符串拼条件（3.3.6 判据明令禁止）。
 *
 * <p>**边界**：薪资/学历/经验分布（AC-15、tasks 3.3.9/3.3.10）不在本端口。它的口径
 * （P50/P90 分位而非均值、「未标注」与「不限」两个独立桶）需要与前端图表一起定，
 * 在此刻写成端口方法等于替 3.3.9 编口径；等该任务开工时在本接口上增量加方法即可（加法，不改已有签名）。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface MetricQueryRepository {

    /**
     * MET-01 岗位数：本期 / 去年同期 / 上一期。
     *
     * <p>调用方：tasks 3.3.2 `MetricQueryService`、3.3.4 `MetricBatchService`。
     */
    MetricCalculator.PositionCounts countPositions(MetricFilter filter);

    /**
     * MET-04 主体数：本期 / 上一期（季度新增是两者之差，不在 SQL 里算）。
     *
     * <p>调用方：tasks 3.3.2、3.3.4。
     */
    MetricCalculator.EnterpriseCounts countEnterprises(MetricFilter filter);

    /**
     * MET-04 覆盖城市数。
     *
     * <p>调用方：tasks 3.3.2、3.3.4。
     */
    long countCities(MetricFilter filter);

    /**
     * MET-02 技能标签数：总数 / 上季度 / 去年同期 / 未映射数。
     *
     * <p>调用方：tasks 3.4.8 `SkillAnalysisService`（趋势）、3.3.2。
     */
    MetricCalculator.SkillTagCounts countSkillTags(MetricFilter filter);

    /**
     * MET-03 AI 相关岗位：本期与去年同期的「分子 / 已判定数 / 未判定数」。
     *
     * <p>未判定单列一列，**不得并进分子或分母**（D-35 三态）。
     *
     * <p>调用方：tasks 3.3.2、3.3.4。
     */
    MetricCalculator.AiRatioCounts countAiRatios(MetricFilter filter);

    /**
     * MET-10 数据质量：导入总数 / 软件相关数（**只统计导入数据**，spec :362）。
     *
     * <p>调用方：tasks 3.2.8 `QualityScoreService` 之外的指标口径（3.3.2）。
     */
    MetricCalculator.DataQualityCounts countDataQuality(MetricFilter filter);

    /**
     * MET-08 区域对比：各市计数（极差与倍数由 2.4.10 算，不在这里算）。
     *
     * <p>调用方：tasks 3.3.8 `RegionDrilldownService`。
     */
    List<MetricCalculator.CityCount> countByCity(MetricFilter filter);

    /**
     * MET-06 行业趋势：单一产业分类的「本期 / 上一期」月度计数。
     *
     * <p>**按分类分别取数**，不在 SQL 里一次算三类：三类互不串是 2.4.9 的判据，
     * 混在一个结果里就得靠调用方再拆，拆错时三类数值互相污染且看不出来。
     *
     * <p>调用方：tasks 3.3.12 `TrendSeriesService`。
     */
    MetricCalculator.MonthlyIndustryCounts countIndustryMonth(MetricFilter filter, PositionCategory category);

    /**
     * MET-04 赛道分布：五类分桶 + 未判定家数 + 企业总数（用于构造期一致性校验）。
     *
     * <p>调用方：tasks 3.3.2（看板赛道卡片）。
     */
    MetricCalculator.TrackCounts countTracks(MetricFilter filter);

    /**
     * MET-07 技能热度：每个标签的三项原始值（频次 / 薪资溢价 / 增速）。
     *
     * <p>权重与归一在 2.4.11 的 `SkillHeatCalculator`；本方法只取原始值。
     *
     * <p>调用方：tasks 3.4.8 `SkillAnalysisService`。
     */
    List<SkillHeatCalculator.SkillMetric> loadSkillMetrics(MetricFilter filter);

    /**
     * MET-09 岗位明细排行：已按需求数降序的 Top N（**不含紧缺指数**，D-23）。
     *
     * <p>调用方：tasks 3.3.6 `DimensionQueryService`（汇总表 + 排行）。
     *
     * @param topN 取前 N 条，必须为正
     */
    List<PositionDetailRanker.PositionDetail> loadPositionDetails(MetricFilter filter, int topN);

    /**
     * 薪资 / 学历 / 经验分布的原始数据（REQ-12、AC-15、tasks 3.3.9/3.3.10）。
     *
     * <p><b>为什么薪资给样本而不是给分位数</b>：分位数算法（最近秩 / 线性插值）是一种口径，
     * 口径要在应用层实现一次（BI-11），落到 SQL 里就成了第二处实现，且换库即变。
     * 样本量受筛选范围约束，按需截断由端口实现控制。
     *
     * <p><b>学历 / 经验的「未标注」在 Map 里就是独立键</b>：DC-07 要求缺失可表达，
     * 合并进「不限」是不可逆的信息丢失，故类型上不允许（键是枚举，两值不同）。
     *
     * @param monthlySalaries     月薪样本（元），只含有值的帖；空列表表示全是缺失
     * @param education           学历分布：枚举 → 岗位数
     * @param experience          经验分布：枚举 → 岗位数
     * @param missingSalaryCount  薪资缺失的岗位数（不进分位样本，单独展示）
     */
    /**
     * 指定某一天的岗位数（MET-01 折线「选季度则按天」，spec :352）。
     *
     * <p>调用方：tasks 3.3.12 `TrendSeriesService`。
     *
     * <p>2026-11-30 增量补入：2.5.1 推导端口时只覆盖了「按月聚合」，而趋势图在季度粒度下按天出点，
     * 缺这个方法就只能把月值摊到每一天（那是编造）。加法新增，未改已有签名。
     */
    long countPositionsOnDay(MetricFilter filter, java.time.LocalDate day);

    record DistributionData(List<Integer> monthlySalaries,
                            Map<EducationLevel, Long> education,
                            Map<ExperienceLevel, Long> experience,
                            long missingSalaryCount) {

        public DistributionData {
            monthlySalaries = monthlySalaries == null ? List.of() : List.copyOf(monthlySalaries);
            education = education == null ? Map.of() : Map.copyOf(education);
            experience = experience == null ? Map.of() : Map.copyOf(experience);
            if (missingSalaryCount < 0) {
                throw new IllegalArgumentException("薪资缺失数不能为负: " + missingSalaryCount);
            }
        }
    }

    /**
     * 取薪资 / 学历 / 经验分布的原始数据。
     *
     * <p>调用方：tasks 3.3.10 `DistributionSummaryService`。
     *
     * <p>本方法在 2.5.1 推导端口时未列（当时该口径待与前端图表一起定，见接口头部说明），
     * 按「加法补」原则在此增量新增，未改已有签名。
     */
    DistributionData loadDistribution(MetricFilter filter);
}
