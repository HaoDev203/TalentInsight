package com.njuit.ti.analysis.infra.adapter;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.PositionDetailRanker;
import com.njuit.ti.analysis.domain.metric.SkillHeatCalculator;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.domain.repository.MetricQueryRepository;
import com.njuit.ti.analysis.infra.mapper.AnalysisQueryMapper;
import com.njuit.ti.common.enums.PositionCategory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 指标取数的真库实现（tasks 5.1.3）。
 *
 * <p><b>只实现有授权数据源的口径</b>，其余显式抛 {@link UnsupportedOperationException}，
 * 由 {@code MetricBatchService#batch} 逐项降级为 {@code MetricValue.uncomputable(reason)}。
 * 这不是「留空待补」：城市 / 赛道 / 薪资 / 学历 / 经验 / 导入质量所需的列在
 * {@code ent_enterprise} / {@code job_post} 上，而 V2 只给 ti_analysis 授了三个分析视图
 * 与 skill_tag / std_position 的 SELECT —— 没有数据源还返回 0，就是把「没算」伪装成「没有」，
 * 违反 BI-12 / DC-07。缺口见 tasks.md 的 5.1 落地记录。
 */
@Profile("!test")
@Repository
public class MetricQueryRepositoryImpl implements MetricQueryRepository {

    /** 明细行里「核心技能」展示几个。多于 3 个会把表格撑成多行，D-23 只要四列。 */
    private static final int CORE_SKILLS_LIMIT = 3;

    private final AnalysisQueryMapper mapper;
    private final PositionDetailRanker ranker = new PositionDetailRanker();

    public MetricQueryRepositoryImpl(AnalysisQueryMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public MetricCalculator.PositionCounts countPositions(MetricFilter filter) {
        String from = monthText(filter.from());
        String to = monthText(filter.to());
        YearMonth f = yearMonth(filter.from());
        YearMonth t = yearMonth(filter.to());
        long span = ChronoUnit.MONTHS.between(f, t) + 1;
        YearMonth prevTo = f.minusMonths(1);
        YearMonth prevFrom = prevTo.minusMonths(span - 1);
        // 三个数必须用同一组筛选条件，否则「本期 252 / 同期 30」比的是两个人群，
        // 同比就会凭空冒出一个假涨幅（BI-11 的同一个坑）。
        Long enterpriseId = filter.enterpriseId();
        Long positionId = filter.stdPositionId();
        Long skillTagId = filter.skillTagId();
        return new MetricCalculator.PositionCounts(
                mapper.countPostsFiltered(from, to, enterpriseId, positionId, skillTagId),
                mapper.countPostsFiltered(text(f.minusMonths(12)), text(t.minusMonths(12)),
                        enterpriseId, positionId, skillTagId),
                mapper.countPostsFiltered(text(prevFrom), text(prevTo),
                        enterpriseId, positionId, skillTagId));
    }

    @Override
    public long countPositionsOnDay(MetricFilter filter, LocalDate day) {
        return mapper.countPostsOnDay(day.toString());
    }

    @Override
    public MetricCalculator.AiRatioCounts countAiRatios(MetricFilter filter) {
        Map<String, Object> current = mapper.aiCounts(monthText(filter.from()), monthText(filter.to()));
        YearMonth f = yearMonth(filter.from());
        YearMonth t = yearMonth(filter.to());
        Map<String, Object> base = mapper.aiCounts(text(f.minusMonths(12)), text(t.minusMonths(12)));
        return new MetricCalculator.AiRatioCounts(
                SqlValues.num(current, "ai"),
                SqlValues.num(current, "judged"),
                SqlValues.num(current, "undetermined"),
                SqlValues.num(base, "ai"),
                SqlValues.num(base, "judged"));
    }

    @Override
    public MetricCalculator.SkillTagCounts countSkillTags(MetricFilter filter) {
        String curFrom = filter.from().startDate().toString();
        String curTo = filter.to().endDate().plusDays(1).toString();
        String lyFrom = filter.from().startDate().minusYears(1).toString();
        String lyTo = filter.to().endDate().minusYears(1).plusDays(1).toString();
        YearMonth prevQuarterTo = yearMonth(filter.from()).minusMonths(1);
        YearMonth prevQuarterFrom = prevQuarterTo.minusMonths(2);
        String qFrom = prevQuarterFrom.atDay(1).toString();
        String qTo = prevQuarterTo.atEndOfMonth().plusDays(1).toString();
        return new MetricCalculator.SkillTagCounts(
                mapper.countSkillTags(curFrom, curTo),
                mapper.countSkillTags(qFrom, qTo),
                mapper.countSkillTags(lyFrom, lyTo),
                mapper.countUnmappedTags());
    }

    // ---- 以下口径当前无授权数据源，显式失败（不返回 0 / 空列表冒充成功）----

    @Override
    public MetricCalculator.EnterpriseCounts countEnterprises(MetricFilter filter) {
        throw unsupported("企业主体数", "需要 ent_enterprise / v_enterprise_for_report，ti_analysis 未获授权（V2 B-3）");
    }

    @Override
    public long countCities(MetricFilter filter) {
        throw unsupported("覆盖城市数", "需要 ent_enterprise.city，ti_analysis 未获授权");
    }

    @Override
    public MetricCalculator.DataQualityCounts countDataQuality(MetricFilter filter) {
        throw unsupported("数据覆盖与质量", "需要 imp_task / imp_row_result，ti_analysis 未获授权");
    }

    @Override
    public List<MetricCalculator.CityCount> countByCity(MetricFilter filter) {
        throw unsupported("区域岗位对比", "需要 job_post.work_city / ent_enterprise.province，分析视图未暴露这两列");
    }

    @Override
    public MetricCalculator.MonthlyIndustryCounts countIndustryMonth(MetricFilter filter,
                                                                     PositionCategory category) {
        throw unsupported("产业趋势", "v_title_for_analysis 有分类但无月份，需与 v_post_for_analysis 按月 join；口径待与 2.4.9 对齐后接入");
    }

    @Override
    public MetricCalculator.TrackCounts countTracks(MetricFilter filter) {
        throw unsupported("赛道分布", "需要 ent_enterprise.track，ti_analysis 未获授权");
    }

    @Override
    public List<SkillHeatCalculator.SkillMetric> loadSkillMetrics(MetricFilter filter) {
        throw unsupported("技能热度", "salaryPremium / growth 需要 job_post 薪资与历史月度序列，当前授权视图无薪资列");
    }

    @Override
    public List<PositionDetailRanker.PositionDetail> loadPositionDetails(MetricFilter filter, int topN) {
        String from = monthText(filter.from());
        String to = monthText(filter.to());
        YearMonth f = yearMonth(filter.from());
        YearMonth t = yearMonth(filter.to());
        Long enterpriseId = filter.enterpriseId();
        Long positionId = filter.stdPositionId();
        Long skillTagId = filter.skillTagId();

        List<Map<String, Object>> currentRows = mapper.positionDemand(
                from, to, enterpriseId, positionId, skillTagId, topN);
        if (currentRows.isEmpty()) {
            // 没有已归一的岗位 = 排行确实是空的（不是没算），返回空列表由前端渲染「无数据」。
            // 未归一的帖子数由总量那格体现，差额见 tasks P-84 ④。
            return List.of();
        }

        // 同期不按同一个 topN 取：今年挤进前 5、去年排第 8 的岗位，若同期也 limit topN
        // 就查不到，会被误判成「基数为 0」，同比从「涨了」变成「不可计算」。
        Map<String, Long> samePeriodLastYear = demandByName(mapper.positionDemand(
                text(f.minusMonths(12)), text(t.minusMonths(12)),
                enterpriseId, positionId, skillTagId, Integer.MAX_VALUE));
        Map<String, List<String>> coreSkills = skillsByPosition(mapper.positionSkills(
                from, to, enterpriseId, positionId, skillTagId));

        List<PositionDetailRanker.PositionRankInput> inputs = new ArrayList<>(currentRows.size());
        for (Map<String, Object> row : currentRows) {
            String name = String.valueOf(SqlValues.raw(row, "position_name"));
            inputs.add(new PositionDetailRanker.PositionRankInput(
                    name,
                    SqlValues.num(row, "demand_count"),
                    samePeriodLastYear.getOrDefault(name, 0L),
                    coreSkills.getOrDefault(name, List.of())));
        }
        List<PositionDetailRanker.PositionDetail> ranked = ranker.rank(inputs);
        return ranked.size() > topN ? List.copyOf(ranked.subList(0, topN)) : ranked;
    }

    private static Map<String, Long> demandByName(List<Map<String, Object>> rows) {
        Map<String, Long> byName = new HashMap<>();
        for (Map<String, Object> row : rows) {
            byName.put(String.valueOf(SqlValues.raw(row, "position_name")),
                    SqlValues.num(row, "demand_count"));
        }
        return byName;
    }

    /** 每岗位取前 {@value #CORE_SKILLS_LIMIT} 个技能；SQL 已按出现帖子数降序排好。 */
    private static Map<String, List<String>> skillsByPosition(List<Map<String, Object>> rows) {
        Map<String, List<String>> byName = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String position = String.valueOf(SqlValues.raw(row, "position_name"));
            List<String> skills = byName.computeIfAbsent(position, key -> new ArrayList<>());
            if (skills.size() < CORE_SKILLS_LIMIT) {
                skills.add(String.valueOf(SqlValues.raw(row, "skill_name")));
            }
        }
        return byName;
    }

    @Override
    public DistributionData loadDistribution(MetricFilter filter) {
        throw unsupported("薪资/学历/经验分布", "需要 job_post 的 salary_* / education / experience，分析视图未暴露这些列");
    }

    private static UnsupportedOperationException unsupported(String metric, String why) {
        return new UnsupportedOperationException(
                metric + "取数尚未接入（tasks 5.1.3 缺口）：" + why);
    }

    private static YearMonth yearMonth(com.njuit.ti.analysis.domain.metric.MonthPeriod month) {
        return YearMonth.of(month.year(), month.month());
    }

    private static String monthText(com.njuit.ti.analysis.domain.metric.MonthPeriod month) {
        return text(yearMonth(month));
    }

    private static String text(YearMonth ym) {
        return String.format("%04d-%02d", ym.getYear(), ym.getMonthValue());
    }
}
