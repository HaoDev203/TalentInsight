package com.njuit.ti.governance.config;

import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.governance.application.AiCollabJudgeService;
import com.njuit.ti.governance.application.NormalizeService;
import com.njuit.ti.governance.application.TagMappingService;
import com.njuit.ti.governance.domain.MappingBaseline;
import com.njuit.ti.governance.domain.NormalizeMatcher;
import com.njuit.ti.governance.domain.QualityScorer;
import com.njuit.ti.governance.domain.repository.AiJudgeSampleReader;
import com.njuit.ti.governance.domain.repository.JobTitleRepository;
import com.njuit.ti.governance.domain.repository.SkillTagRepository;
import com.njuit.ti.governance.domain.repository.StandardPositionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.time.Clock;
import java.util.List;

/**
 * 治理域的容器装配（tasks 5.1.2）。
 *
 * <p>两类东西不是 {@code @Service}：
 * <ol>
 *   <li><b>需要标量/集合参数的三个服务</b>（{@code int sampleSize}、{@code List<Candidate>}、
 *       {@code List<MappingBaseline>}）。Spring 无法把裸 {@code int} 注入构造器，
 *       而为 {@code List<X>} 提供 bean 会与「按类型收集 bean」的默认语义撞车——</li>
 * </ol>
 * 把它们写成显式 {@code @Bean}，参数由这里给死，装配关系一眼可见，也不会随组件扫描顺序漂移。
 *
 */
@Profile("!test")
@Configuration
public class GovernanceConfig {


    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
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
        // 候选集来自标准岗位库（含别名与关键词）。别名/关键词目前在 std_position 上没有列，
        // 故候选集为空——归一会退化为「人工指定」路径，系统建议为空而不是瞎猜。
        // 该缺口已在 tasks.md 登记。
        return new NormalizeService(jobTitles, positions, matcher, List.of());
    }

    @Bean
    public TagMappingService tagMappingService(SkillTagRepository repository, LlmClient llm, Clock clock) {
        // 映射基线（外部标签名 → 课程标签）原属 seed 数据，当前未播种；
        // 空基线意味着不产生基线建议，映射仍需人工确认（DC-06 要求人工确认后才生效）。
        return new TagMappingService(repository, llm, List.<MappingBaseline>of(), clock);
    }

    @Bean
    public AiCollabJudgeService aiCollabJudgeService(StandardPositionRepository repository,
                                                     AiJudgeSampleReader samples,
                                                     LlmClient llm,
                                                     @Value("${ti.governance.ai-sample-size:5}") int sampleSize) {
        return new AiCollabJudgeService(repository, samples, llm, sampleSize);
    }
}
