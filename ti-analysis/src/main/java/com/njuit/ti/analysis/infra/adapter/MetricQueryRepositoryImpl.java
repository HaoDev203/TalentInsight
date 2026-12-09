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
 * <p><b>只实现有数据源的口径</b>，其余显式抛 {@link UnsupportedOperationException}，
 * 由 {@code MetricBatchService#batch} 逐项降级为 {@code MetricValue.uncomputable(reason)}。
 * 没有数据源还返回 0，就是把「没算」伪装成「没有」，违反 BI-12 / DC-07。
 *
 * <p><b>两类缺口必须分开看（2026-12-08 / V16 后）：</b>
 * ① <b>缺通道</b>——企业、区域、导入三条数据源原本没有视图，`ti_analysis` 对
 * {@code ent_enterprise} / {@code job_post.work_city} / {@code imp_row_result} 无 SELECT；
 * `V16` 建了三个只读视图后这三项（MET-04 / MET-08 / MET-10）已可算。
 * ② <b>缺口径</b>——MET-06 的「有效职位」（OI-10）与 MET-07 的三项权重（OI-11）尚未裁决，
 * 薪资列也未进任何视图；这一类的补法是**先让人定口径**，不是再开一个视图。
 * 分布类取数（P-35）同理：口径与前端图表要一起定，此刻写死等于替业务编规则。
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
        // 与 countPositions 同一组条件：本期与同期必须比同一群帖子，否则占比差值没有意义。
        Map<String, Object> current = mapper.aiCounts(monthText(filter.from()), monthText(filter.to()),
                filter.enterpriseId(), filter.stdPositionId(), filter.skillTagId());
        YearMonth f = yearMonth(filter.from());
        YearMonth t = yearMonth(filter.to());
        Map<String, Object> base = mapper.aiCounts(text(f.minusMonths(12)), text(t.minusMonths(12)),
                filter.enterpriseId(), filter.stdPositionId(), filter.skillTagId());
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

    // ---- 以下口径当前无数据源，显式失败（不返回 0 / 空列表冒充成功）----
    //
    // 2026-12-08（V16）起，MET-04 / MET-08 / MET-10 三项已从这一组移出——它们缺的从来不是
    // 算法，是读通道：v_enterprise_for_analysis / v_post_region_for_analysis /
    // v_import_row_for_analysis 三个视图落地后，三条取数各自有了实现（见上方三个方法）。
    // 仍留在这一组的是「口径本身还没定」的那几项（MET-06 的 OI-10、MET-07 的 OI-11 与薪资列），
    // 以及本期不验收的分布类取数（P-35）。**不要把「缺数据源」与「缺口径」混成一类**：
    // 前者补一个视图就行，后者要人先定口径。

    @Override
    public MetricCalculator.EnterpriseCounts countEnterprises(MetricFilter filter) {
        // 两个数都是「累计到期末」：主数值是总数、差值是季度新增（AC-57 的 28416 / 416）。
        // 左闭右开，避免月末毫秒值漏行；省份可空 = 不限。
        String endExclusive = filter.to().endDate().plusDays(1).toString();
        String prevEndExclusive = filter.from().startDate().toString();
        Map<String, Object> row = mapper.enterpriseCounts(
                endExclusive, prevEndExclusive, filter.province());
        return new MetricCalculator.EnterpriseCounts(
                SqlValues.num(row, "current_total"), SqlValues.num(row, "previous_total"));
    }

    @Override
    public long countCities(MetricFilter filter) {
        throw unsupported("覆盖城市数", "需要 ent_enterprise.city（v_enterprise_for_analysis 已有该列，但本指标当前无调用方，按极简不实现）");
    }

    @Override
    public MetricCalculator.DataQualityCounts countDataQuality(MetricFilter filter) {
        // 分母＝导入成功行数，分子＝其中已归入三类的岗位数（spec v3.14 的 MET-10 口径）。
        // 时间窗落在导入时刻；企业 / 岗位 / 技能三维对它不成立，故不接。
        String from = filter.from().startDate().toString();
        String to = filter.to().endDate().plusDays(1).toString();
        Map<String, Object> row = mapper.importQualityCounts(from, to);
        return new MetricCalculator.DataQualityCounts(
                SqlValues.num(row, "imported_total"), SqlValues.num(row, "software_related"));
    }

    /**
     * MET-08 各市岗位数。
     *
     * <p>城市名由 {@link MetricCalculator.CityCount} 的构造期校验守住：空城市会让区域对比
     * 丢一个维度、且极差看起来「少了一个市」。{@code work_city} 是 {@code NOT NULL}，
     * 真出现空值就是视图接错了列，此时抛异常比返回一行空城市名有用（失败显式）。
     */
    @Override
    public List<MetricCalculator.CityCount> countByCity(MetricFilter filter) {
        List<Map<String, Object>> rows = mapper.postCountByCity(
                monthText(filter.from()), monthText(filter.to()), filter.province(),
                filter.enterpriseId(), filter.stdPositionId(), filter.skillTagId());
        List<MetricCalculator.CityCount> cities = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            cities.add(new MetricCalculator.CityCount(
                    String.valueOf(SqlValues.raw(row, "city")),
                    SqlValues.num(row, "post_count")));
        }
        return cities;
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
        // 覆盖城市（v3.17）：界面用它替代「同比」列——系统只有一期数据，同期分母恒为 0，
        // 同比每一行都只能是「不可计算」。口径本身仍在（yoy / yoyReason 照旧返回）。
        Map<String, List<String>> cities = citiesByPosition(mapper.positionCities(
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
        List<PositionDetailRanker.PositionDetail> ranked = ranker.rank(inputs, cities);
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

    /**
     * 每岗位的城市列表（**全量返回，不在这里截断**）。
     *
     * <p>截断属展示决策，放前端：若这里只留 3 个，界面上的「等 N 城」就数不出真实总数
     * （永远显示「等 3 城」）。同一口径两处各截一次，必然对不上（BI-11）。
     *
     * <p>SQL 已按该岗位内该城市的帖数降序，故列表顺序即展示顺序。
     */
    private static Map<String, List<String>> citiesByPosition(List<Map<String, Object>> rows) {
        Map<String, List<String>> byName = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String city = String.valueOf(SqlValues.raw(row, "work_city"));
            if (city.isBlank() || "null".equals(city)) {
                // work_city 是 NOT NULL；真出现空值说明视图列接错，跳过而不是显示「null」
                continue;
            }
            String position = String.valueOf(SqlValues.raw(row, "position_name"));
            byName.computeIfAbsent(position, key -> new ArrayList<>()).add(city);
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
