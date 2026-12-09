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
        // 候选集不再在这里快照（v4.88，P-72 部分关闭）：服务每次取建议都现查
        // `std_position` 里启用的岗位，新建/停用立刻生效。
        // 快照的失效方式很难被发现——「刚建的岗位下拉里没有」会被当成前端 bug，
        // 而真正的代价是待归一队列在无建议时无人可确认（页面没有可选项）。
        // 别名与关键词仍无列（DB-CUT-03 裁掉别名表），故只有精确名一级自动命中。
        return new NormalizeService(jobTitles, positions, matcher);
    }

    @Bean
    public TagMappingService tagMappingService(SkillTagRepository repository, LlmClient llm, Clock clock) {
        // 基线词表（外部词 → 课程锚点）仍按 OI-13 由数据提供，当前未播种：空基线意味着
        // 第 ① 级「精确名」通道不产生建议，全部未映射外部词交给 T-02 在课程标签全集内
        // 判语义——这正是 v4.89「AI 模型辅助匹配」的形态。课程标签本身由
        // CourseTagService 现查，不在装配处做快照。
        // 无论走哪一级，suggest 只写 map_suggested_*，映射仍需人工确认（DC-06 / BI-10）。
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
