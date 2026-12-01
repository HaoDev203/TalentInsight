package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.analysis.application.CurriculumGapAnalyzer;
import com.njuit.ti.analysis.application.DimensionQueryService;
import com.njuit.ti.analysis.application.ExtractRetryService;
import com.njuit.ti.analysis.application.ExtractRetryTriggerService;
import com.njuit.ti.analysis.application.ExtractWriteBackService;
import com.njuit.ti.analysis.application.MetricBatchService;
import com.njuit.ti.analysis.application.MetricQueryService;
import com.njuit.ti.analysis.application.MonthlyDemandRebuildService;
import com.njuit.ti.analysis.application.RegionDrilldownService;
import com.njuit.ti.analysis.application.SkillAnalysisService;
import com.njuit.ti.analysis.application.TrendSeriesService;
import com.njuit.ti.analysis.domain.port.CooccurrenceReader;
import com.njuit.ti.analysis.domain.port.CourseCoverageReader;
import com.njuit.ti.analysis.domain.port.CurriculumGapCache;
import com.njuit.ti.analysis.domain.port.DemandTagSource;
import com.njuit.ti.analysis.domain.port.PendingExtractReader;
import com.njuit.ti.analysis.domain.port.SkillExtractStateWriter;
import com.njuit.ti.analysis.domain.port.SkillTagReader;
import com.njuit.ti.analysis.domain.repository.InMemoryMetricQueryRepository;
import com.njuit.ti.analysis.domain.repository.InMemoryMonthlyDemandRepository;
import com.njuit.ti.analysis.domain.repository.InMemoryMonthlyDemandSource;
import com.njuit.ti.analysis.domain.repository.MetricQueryRepository;
import com.njuit.ti.analysis.domain.repository.MonthlyDemandRepository;
import com.njuit.ti.analysis.domain.repository.MonthlyDemandSource;
import com.njuit.ti.analysis.domain.port.FakeCourseCoverageReader;
import com.njuit.ti.analysis.domain.port.FakeCooccurrenceReader;
import com.njuit.ti.analysis.domain.port.FakeCurriculumGapCache;
import com.njuit.ti.analysis.domain.port.FakeDemandTagSource;
import com.njuit.ti.analysis.domain.port.FakePendingExtractReader;
import com.njuit.ti.analysis.domain.port.FakeSkillExtractStateWriter;
import com.njuit.ti.analysis.domain.port.FakeSkillTagReader;
import com.njuit.ti.analysis.infra.llm.FakeLlmClient;
import com.njuit.ti.common.infra.llm.LlmClient;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/**
 * 分析域 Controller 测试的公共装配（tasks 4.4.1~4.4.12）。
 *
 * <p>共享一份的理由与采集/治理两域相同：{@code @SpringBootTest} 会把该模块所有
 * {@code @RestController} 装起来，任何一个 Controller 缺依赖，全部用例的上下文都起不来。
 *
 * <p>只装配端口替身与应用服务；Controller 由组件扫描创建，测试与生产跑同一份代码。
 *
 * <p><b>时钟固定。</b>季度/年度折线按天、按月展开，用系统时钟会让用例在月末或跨年那天
 * 换一个结果（例如 12 月跑出来 31 个点、2 月跑出来 29 个点），而失败信息只会写
 * 「数组长度不匹配」。固定到 2026-12-01 东八区，与治理域同一时刻。
 */
@TestConfiguration
public class AnalysisTestFixtures {

    /** 固定时刻：2026-12-01 10:00 东八区。 */
    public static final Instant FIXED_INSTANT = Instant.parse("2026-12-01T02:00:00Z");

    @Bean
    public Clock analysisClock() {
        return Clock.fixed(FIXED_INSTANT, ZoneId.of("Asia/Shanghai"));
    }

    @Bean
    public InMemoryMetricQueryRepository metricQueryRepository() {
        return new InMemoryMetricQueryRepository();
    }

    @Bean
    public MetricQueryService metricQueryService(MetricQueryRepository repository) {
        return new MetricQueryService(repository);
    }

    @Bean
    public MetricBatchService metricBatchService(MetricQueryRepository repository) {
        return new MetricBatchService(repository);
    }

    // --- 4.4.3/4.4.4 多维查询、区域下钻、趋势：三个服务共用同一个取数端口 ---

    @Bean
    public DimensionQueryService dimensionQueryService(MetricQueryRepository repository) {
        return new DimensionQueryService(repository);
    }

    @Bean
    public RegionDrilldownService regionDrilldownService(MetricQueryRepository repository) {
        return new RegionDrilldownService(repository);
    }

    @Bean
    public TrendSeriesService trendSeriesService(MetricQueryRepository repository) {
        return new TrendSeriesService(repository);
    }

    // --- 4.4.5/4.4.6 技能共现与补抽 ---

    @Bean
    public FakeCooccurrenceReader cooccurrenceReader() {
        return new FakeCooccurrenceReader();
    }

    @Bean
    public SkillAnalysisService skillAnalysisService(MetricQueryRepository repository,
                                                     CooccurrenceReader cooccurrence) {
        return new SkillAnalysisService(repository, cooccurrence);
    }

    @Bean
    public FakeSkillTagReader skillTagReader() {
        return new FakeSkillTagReader();
    }

    @Bean
    public FakePendingExtractReader pendingExtractReader() {
        return new FakePendingExtractReader();
    }

    @Bean
    public FakeSkillExtractStateWriter skillExtractStateWriter() {
        return new FakeSkillExtractStateWriter();
    }

    @Bean
    public ExtractRetryService extractRetryService(Clock clock) {
        return new ExtractRetryService(clock);
    }

    /**
     * 装配顺序上的一处刻意写法：参数类型写**具体替身**而不是 {@link SkillExtractStateWriter}。
     *
     * <p>{@code FeignClientsRegistrar} 把每个 {@code @FeignClient} 都注册成 {@code primary=true}，
     * 于是按接口类型注入时它会抢先命中 `FeignSkillExtractStateWriter`，而那个 bean 需要
     * `spring-cloud-loadbalancer` 才能创建（本模块未引），上下文直接起不来。
     * 再给自己的替身加 {@code @Primary} 也不行——两个 primary 会变成 NoUniqueBeanDefinition。
     * 用具体类型注入绕开这场竞争，同时不影响「生产用的是 Feign 实现」这一事实。
     */
    @Bean
    public ExtractWriteBackService extractWriteBackService(FakeSkillExtractStateWriter writer) {
        return new ExtractWriteBackService(writer);
    }

    @Bean
    public ExtractRetryTriggerService extractRetryTriggerService(PendingExtractReader reader,
                                                                 ExtractRetryService retryService,
                                                                 ExtractWriteBackService writeBack) {
        return new ExtractRetryTriggerService(reader, retryService, writeBack);
    }

    // --- 4.4.9/4.4.10 月度需求重算 ---

    @Bean
    public InMemoryMonthlyDemandSource monthlyDemandSource() {
        return new InMemoryMonthlyDemandSource();
    }

    @Bean
    public InMemoryMonthlyDemandRepository monthlyDemandRepository() {
        return new InMemoryMonthlyDemandRepository();
    }

    @Bean
    public MonthlyDemandRebuildService monthlyDemandRebuildService(MonthlyDemandSource source,
                                                                   MonthlyDemandRepository repository,
                                                                   Clock clock) {
        return new MonthlyDemandRebuildService(source, repository, clock);
    }

    // --- 4.4.11/4.4.12 课程缺口分析 ---

    @Bean
    public FakeLlmClient llmClient() {
        return new FakeLlmClient().returning("{\"gaps\":[]}");
    }

    @Bean
    public FakeDemandTagSource demandTagSource() {
        return new FakeDemandTagSource();
    }

    @Bean
    public FakeCourseCoverageReader courseCoverageReader() {
        return new FakeCourseCoverageReader();
    }

    @Bean
    public FakeCurriculumGapCache curriculumGapCache() {
        return new FakeCurriculumGapCache();
    }

    @Bean
    public CurriculumGapAnalyzer curriculumGapAnalyzer(LlmClient llm, DemandTagSource demand,
                                                       CourseCoverageReader coverage,
                                                       CurriculumGapCache cache) {
        // 阈值取生产默认 3：用例里「依据不足」的场景要正好踩到同一条线，改常量不该靠改测试
        return new CurriculumGapAnalyzer(llm, demand, coverage, cache,
                CurriculumGapAnalyzer.DEFAULT_MIN_DEMAND_TAGS);
    }
}
