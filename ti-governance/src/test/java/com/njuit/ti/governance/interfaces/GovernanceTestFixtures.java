package com.njuit.ti.governance.interfaces;

import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.governance.application.AiCollabJudgeService;
import com.njuit.ti.governance.application.NormalizeService;
import com.njuit.ti.governance.application.TagMappingService;
import com.njuit.ti.governance.domain.MappingBaseline;
import com.njuit.ti.governance.domain.NormalizeMatcher;
import com.njuit.ti.governance.domain.QualityScorer;
import com.njuit.ti.governance.domain.repository.FakeAiJudgeSampleReader;
import com.njuit.ti.governance.domain.repository.FakeEnterpriseJdReader;
import com.njuit.ti.governance.domain.repository.InMemoryCleaningRuleRepository;
import com.njuit.ti.governance.domain.repository.InMemoryDqIssueRepository;
import com.njuit.ti.governance.domain.repository.InMemoryEnterpriseRepository;
import com.njuit.ti.governance.domain.repository.InMemoryJobPostQuery;
import com.njuit.ti.governance.domain.repository.InMemoryJobTitleRepository;
import com.njuit.ti.governance.domain.repository.InMemorySkillTagRepository;
import com.njuit.ti.governance.domain.repository.InMemoryStandardPositionRepository;
import com.njuit.ti.governance.domain.repository.JobTitleRepository;
import com.njuit.ti.governance.domain.repository.SkillTagRepository;
import com.njuit.ti.governance.domain.repository.StandardPositionRepository;
import com.njuit.ti.governance.infra.llm.FakeLlmClient;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

/**
 * 治理域 Controller 测试的公共装配（tasks 4.3.1~4.3.6）。
 *
 * <p><b>为什么共享一份而不是每类各写一份</b>：{@code @SpringBootTest} 会把该模块所有
 * {@code @RestController} 都装起来——任何一个 Controller 缺依赖，所有用例的上下文都起不来。
 * 各写一份的话，新增一个 Controller 要记得回头改四份配置，漏一处表现成「与本段无关的用例突然红」。
 *
 * <p><b>时钟固定</b>：归一确认时间与映射确认时间都由服务端时钟给出（前端回传可被倒填），
 * 固定成 {@link #FIXED_NOW} 才能断言「写进去的就是服务端那一刻」，而不是「大概是今天」。
 *
 * <p><b>tasks 5.1.2 起只保留两类 bean</b>：端口替身，以及三个「带标量/集合参数」的服务
 * （它们的生产装配在 {@code GovernanceConfig}，该类带 {@code @Profile("!test")} 故测试里不生效）。
 * 其余七个加了 {@code @Service} 的服务由生产容器创建，测试里再 {@code @Bean} 一份会同名冲突。
 */
@TestConfiguration
public class GovernanceTestFixtures {

    /** 固定时钟的东八区时刻；与 {@link #clock()} 的 instant 必须对应。 */
    public static final String FIXED_NOW = "2026-12-01T10:00:00";

    @Bean
    public Clock clock() {
        return Clock.fixed(Instant.parse("2026-12-01T02:00:00Z"), ZoneId.of("Asia/Shanghai"));
    }

    @Bean
    public InMemoryJobTitleRepository jobTitleRepository() {
        return new InMemoryJobTitleRepository();
    }

    @Bean
    public InMemoryStandardPositionRepository standardPositionRepository() {
        return new InMemoryStandardPositionRepository();
    }

    @Bean
    public InMemoryDqIssueRepository dqIssueRepository() {
        // 本段的用例不碰质量评分，分母（参与质检的记录数）取 0 即可；评分口径由 3.2.8 的用例守
        return new InMemoryDqIssueRepository(0);
    }

    @Bean
    public InMemoryCleaningRuleRepository cleaningRuleRepository() {
        return new InMemoryCleaningRuleRepository();
    }

    @Bean
    public InMemorySkillTagRepository skillTagRepository() {
        return new InMemorySkillTagRepository();
    }

    @Bean
    public InMemoryJobPostQuery jobPostQuery() {
        return new InMemoryJobPostQuery();
    }

    @Bean
    public InMemoryEnterpriseRepository enterpriseRepository() {
        return new InMemoryEnterpriseRepository();
    }

    @Bean
    public FakeEnterpriseJdReader enterpriseJdReader() {
        return new FakeEnterpriseJdReader();
    }

    @Bean
    public FakeAiJudgeSampleReader aiJudgeSampleReader() {
        return new FakeAiJudgeSampleReader();
    }

    @Bean
    public QualityScorer qualityScorer() {
        return new QualityScorer();
    }

    @Bean
    public NormalizeMatcher normalizeMatcher() {
        return new NormalizeMatcher();
    }

    @Bean
    public NormalizeService normalizeService(JobTitleRepository jobTitles,
                                             StandardPositionRepository positions,
                                             NormalizeMatcher matcher) {
        return new NormalizeService(jobTitles, positions, matcher, candidates());
    }

    @Bean
    public LlmClient llmClient() {
        // 本段不验证映射建议的生成（那是 3.4.5 的用例），给一个空结果即可；被调用即说明走错了路径
        return new FakeLlmClient().returning("{\"items\":[]}");
    }

    @Bean
    public TagMappingService tagMappingService(SkillTagRepository tags, LlmClient llm, Clock clock) {
        // 基线词表由数据给出（OI-13），本段不导入 → 空列表；精确名通道因此不生效，不影响映射确认
        return new TagMappingService(tags, llm, List.<MappingBaseline>of(), clock);
    }

    @Bean
    public AiCollabJudgeService aiCollabJudgeService(InMemoryStandardPositionRepository positions,
                                                     FakeAiJudgeSampleReader samples,
                                                     LlmClient llm) {
        return new AiCollabJudgeService(positions, samples, llm, 3);
    }

    /**
     * 归一候选集（别名与关键词没有表，DB-CUT-03 裁掉别名表，由调用方提供基线词表）。
     *
     * <p>三个候选覆盖三条匹配路径：精确名 / 别名 / 关键词，与 2.4.3 的用例同一套词。
     */
    private static List<NormalizeMatcher.Candidate> candidates() {
        return List.of(
                new NormalizeMatcher.Candidate(1L, "Java 开发工程师",
                        List.of("Java 开发"), List.of("java")),
                new NormalizeMatcher.Candidate(2L, "前端开发工程师",
                        List.of("Web 前端"), List.of("前端")),
                new NormalizeMatcher.Candidate(3L, "数据分析师",
                        List.of(), List.of("数据分析")));
    }
}
