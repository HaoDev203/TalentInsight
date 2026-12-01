package com.njuit.ti.analysis.domain.repository;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MetricCode;
import com.njuit.ti.analysis.domain.metric.PositionDetailRanker;
import com.njuit.ti.analysis.domain.metric.SkillHeatCalculator;
import com.njuit.ti.common.enums.PositionCategory;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@link MetricQueryRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>这是 **Fake 而非 Stub**：它不解析筛选条件，只按用例预先塞进去的「口径输入」原样返回，
 * 并把最后一次收到的 filter 记下来供断言。原因是本端口的正确性在真库侧（SQL 与索引），
 * 内存里再实现一遍筛选逻辑等于把 SQL 抄成 Java，抄错时两边一起错、用例照样通过。
 *
 * <p>默认全零/空：具备「一条数据都没有」的确定语义，正好用来验证「无数据」与「0 值」
 * 在指标层被区分开（BI-12）。用例要用非空数据时逐个 set，不会出现「忘记设置」的隐式默认。
 */
public final class InMemoryMetricQueryRepository implements MetricQueryRepository {

    private MetricCalculator.PositionCounts positions = new MetricCalculator.PositionCounts(0, 0, 0);
    private MetricCalculator.EnterpriseCounts enterprises = new MetricCalculator.EnterpriseCounts(0, 0);
    private long cities;
    private MetricCalculator.SkillTagCounts skillTags = new MetricCalculator.SkillTagCounts(0, 0, 0, 0);
    private MetricCalculator.AiRatioCounts aiRatios = new MetricCalculator.AiRatioCounts(0, 0, 0, 0, 0);
    private MetricCalculator.DataQualityCounts dataQuality = new MetricCalculator.DataQualityCounts(0, 0);
    private List<MetricCalculator.CityCount> cityCounts = new ArrayList<>();
    private final Map<PositionCategory, MetricCalculator.MonthlyIndustryCounts> industry =
            new LinkedHashMap<>();
    private MetricCalculator.TrackCounts tracks =
            new MetricCalculator.TrackCounts(Map.of(), 0, 0);
    private List<SkillHeatCalculator.SkillMetric> skillMetrics = new ArrayList<>();
    private List<PositionDetailRanker.PositionDetail> positionDetails = new ArrayList<>();
    private final Map<com.njuit.ti.analysis.domain.metric.MonthPeriod,
            MetricCalculator.PositionCounts> positionsByMonth = new LinkedHashMap<>();
    private final Map<java.time.LocalDate, Long> dayCounts = new LinkedHashMap<>();
    private MetricQueryRepository.DistributionData distribution =
            new MetricQueryRepository.DistributionData(List.of(), Map.of(), Map.of(), 0);

    private MetricFilter lastFilter;
    private int queryCount;

    /**
     * 故障注入：按指标编码让对应取数方法抛异常。
     *
     * <p>用于 3.3.3「任一指标失败不影响其余返回」——不注入故障就无法把「降级为不可计算」
     * 与「本来就没有数据」区分开。
     */
    private final Set<MetricCode> failures = EnumSet.noneOf(MetricCode.class);

    public InMemoryMetricQueryRepository withFailure(MetricCode code) {
        this.failures.add(code);
        return this;
    }

    /**
     * 恢复到「一条数据都没有」的初始态。
     *
     * <p>必须显式提供：{@code @SpringBootTest} 的上下文在测试类之间**被缓存复用**，
     * 端口替身是单例，于是「谁先跑谁配置数据」会决定后一个类看到什么。曾经的表现是：
     * 某个类先塞了 30 条岗位，随后看板类断言 `MET-01 = 0` 直接失败，而失败信息里
     * 看不出与前者有任何关系。每个用例 {@code @BeforeEach} 调一次即可消除这种顺序耦合。
     */
    public InMemoryMetricQueryRepository reset() {
        positions = new MetricCalculator.PositionCounts(0, 0, 0);
        enterprises = new MetricCalculator.EnterpriseCounts(0, 0);
        cities = 0;
        skillTags = new MetricCalculator.SkillTagCounts(0, 0, 0, 0);
        aiRatios = new MetricCalculator.AiRatioCounts(0, 0, 0, 0, 0);
        dataQuality = new MetricCalculator.DataQualityCounts(0, 0);
        cityCounts = new ArrayList<>();
        industry.clear();
        tracks = new MetricCalculator.TrackCounts(Map.of(), 0, 0);
        skillMetrics = new ArrayList<>();
        positionDetails = new ArrayList<>();
        positionsByMonth.clear();
        dayCounts.clear();
        distribution = new MetricQueryRepository.DistributionData(List.of(), Map.of(), Map.of(), 0);
        failures.clear();
        lastFilter = null;
        queryCount = 0;
        return this;
    }

    private void failIfConfigured(MetricCode code) {
        if (failures.contains(code)) {
            throw new IllegalStateException("模拟取数失败：" + code.code());
        }
    }

    public InMemoryMetricQueryRepository withPositions(MetricCalculator.PositionCounts value) {
        this.positions = value;
        return this;
    }

    public InMemoryMetricQueryRepository withEnterprises(MetricCalculator.EnterpriseCounts value) {
        this.enterprises = value;
        return this;
    }

    public InMemoryMetricQueryRepository withCities(long value) {
        this.cities = value;
        return this;
    }

    public InMemoryMetricQueryRepository withSkillTags(MetricCalculator.SkillTagCounts value) {
        this.skillTags = value;
        return this;
    }

    public InMemoryMetricQueryRepository withAiRatios(MetricCalculator.AiRatioCounts value) {
        this.aiRatios = value;
        return this;
    }

    public InMemoryMetricQueryRepository withDataQuality(MetricCalculator.DataQualityCounts value) {
        this.dataQuality = value;
        return this;
    }

    public InMemoryMetricQueryRepository withCityCounts(List<MetricCalculator.CityCount> value) {
        this.cityCounts = List.copyOf(value);
        return this;
    }

    public InMemoryMetricQueryRepository withIndustry(PositionCategory category,
                                                      MetricCalculator.MonthlyIndustryCounts value) {
        this.industry.put(category, value);
        return this;
    }

    public InMemoryMetricQueryRepository withTracks(MetricCalculator.TrackCounts value) {
        this.tracks = value;
        return this;
    }

    public InMemoryMetricQueryRepository withSkillMetrics(List<SkillHeatCalculator.SkillMetric> value) {
        this.skillMetrics = List.copyOf(value);
        return this;
    }

    public InMemoryMetricQueryRepository withPositionDetails(List<PositionDetailRanker.PositionDetail> value) {
        this.positionDetails = List.copyOf(value);
        return this;
    }

    /** 按月份指定 MET-01 的三档值；未指定的月份回落到 {@link #withPositions} 的默认值。 */
    public InMemoryMetricQueryRepository withPositionsFor(
            com.njuit.ti.analysis.domain.metric.MonthPeriod month,
            MetricCalculator.PositionCounts value) {
        this.positionsByMonth.put(month, value);
        return this;
    }

    /** 按天指定岗位数（季度粒度趋势用）；未指定的日期为 0。 */
    public InMemoryMetricQueryRepository withDayCount(java.time.LocalDate day, long value) {
        this.dayCounts.put(day, value);
        return this;
    }

    public InMemoryMetricQueryRepository withDistribution(MetricQueryRepository.DistributionData value) {
        this.distribution = value;
        return this;
    }

    /** 最后一次收到的筛选条件，用于断言「口径入参确实透传下来」。 */
    public MetricFilter lastFilter() {
        return lastFilter;
    }

    /** 本端口被调用的总次数，用于 3.3.3「首屏一次取 9 项」这类次数断言。 */
    public int queryCount() {
        return queryCount;
    }

    @Override
    public MetricCalculator.PositionCounts countPositions(MetricFilter filter) {
        record(filter);
        failIfConfigured(MetricCode.MET_01);
        if (filter.from().equals(filter.to()) && !positionsByMonth.isEmpty()) {
            // 一旦按月份配置过，未配置的月份就是「没有数据」——不能回落到整段默认值，
            // 否则「某月为 0」会被默认值填成非 0，用例与真实数据都会失真。
            return positionsByMonth.getOrDefault(filter.from(),
                    new MetricCalculator.PositionCounts(0, 0, 0));
        }
        return positions;
    }

    @Override
    public long countPositionsOnDay(MetricFilter filter, java.time.LocalDate day) {
        record(filter);
        failIfConfigured(MetricCode.MET_01);
        return dayCounts.getOrDefault(day, 0L);
    }

    @Override
    public MetricCalculator.EnterpriseCounts countEnterprises(MetricFilter filter) {
        record(filter);
        failIfConfigured(MetricCode.MET_04);
        return enterprises;
    }

    @Override
    public long countCities(MetricFilter filter) {
        record(filter);
        failIfConfigured(MetricCode.MET_04);
        return cities;
    }

    @Override
    public MetricCalculator.SkillTagCounts countSkillTags(MetricFilter filter) {
        record(filter);
        failIfConfigured(MetricCode.MET_02);
        return skillTags;
    }

    @Override
    public MetricCalculator.AiRatioCounts countAiRatios(MetricFilter filter) {
        record(filter);
        failIfConfigured(MetricCode.MET_03);
        return aiRatios;
    }

    @Override
    public MetricCalculator.DataQualityCounts countDataQuality(MetricFilter filter) {
        record(filter);
        failIfConfigured(MetricCode.MET_10);
        return dataQuality;
    }

    @Override
    public List<MetricCalculator.CityCount> countByCity(MetricFilter filter) {
        record(filter);
        failIfConfigured(MetricCode.MET_08);
        return List.copyOf(cityCounts);
    }

    @Override
    public MetricCalculator.MonthlyIndustryCounts countIndustryMonth(MetricFilter filter,
                                                                     PositionCategory category) {
        record(filter);
        failIfConfigured(MetricCode.MET_06);
        if (category == null) {
            throw new IllegalArgumentException("产业分类不能为空（CK-07）");
        }
        MetricCalculator.MonthlyIndustryCounts value = industry.get(category);
        if (value == null) {
            throw new IllegalStateException("用例未配置该分类的口径输入：" + category);
        }
        return value;
    }

    @Override
    public MetricCalculator.TrackCounts countTracks(MetricFilter filter) {
        record(filter);
        failIfConfigured(MetricCode.MET_04);
        return tracks;
    }

    @Override
    public List<SkillHeatCalculator.SkillMetric> loadSkillMetrics(MetricFilter filter) {
        record(filter);
        failIfConfigured(MetricCode.MET_07);
        return List.copyOf(skillMetrics);
    }

    @Override
    public List<PositionDetailRanker.PositionDetail> loadPositionDetails(MetricFilter filter, int topN) {
        record(filter);
        failIfConfigured(MetricCode.MET_09);
        if (topN <= 0) {
            throw new IllegalArgumentException("排行条数必须为正：" + topN);
        }
        List<PositionDetailRanker.PositionDetail> result = new ArrayList<>();
        for (PositionDetailRanker.PositionDetail detail : positionDetails) {
            if (result.size() == topN) {
                break;
            }
            result.add(detail);
        }
        return result;
    }

    @Override
    public MetricQueryRepository.DistributionData loadDistribution(MetricFilter filter) {
        record(filter);
        return distribution;
    }

    private void record(MetricFilter filter) {
        if (filter == null) {
            throw new IllegalArgumentException("筛选条件不能为空");
        }
        this.lastFilter = filter;
        this.queryCount++;
    }
}
