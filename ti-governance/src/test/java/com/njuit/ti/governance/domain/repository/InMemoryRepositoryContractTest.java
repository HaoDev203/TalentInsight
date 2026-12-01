package com.njuit.ti.governance.domain.repository;

import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.enums.IssueStatus;
import com.njuit.ti.common.enums.NormalizeMode;
import com.njuit.ti.common.enums.PositionCategory;
import com.njuit.ti.common.enums.PositionCreatedSource;
import com.njuit.ti.common.enums.PositionStatus;
import com.njuit.ti.common.enums.Province;
import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.common.enums.RuleAction;
import com.njuit.ti.common.enums.RuleType;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.TagCreatedSource;
import com.njuit.ti.common.enums.TagDimension;
import com.njuit.ti.common.enums.TagType;
import com.njuit.ti.common.enums.Track;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.governance.domain.CleaningRule;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.Enterprise;
import com.njuit.ti.governance.domain.JobTitle;
import com.njuit.ti.governance.domain.PostRecord;
import com.njuit.ti.governance.domain.QualityScorer;
import com.njuit.ti.governance.domain.SkillTag;
import com.njuit.ti.governance.domain.StandardPosition;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.5.2：治理域内存替身的行为契约。
 *
 * <p>重点不在「存取能通」，而在三条**条件更新**语义与一处**口径**：
 * 重复确认返回 false 而不是覆盖、已判定的 AI 三态/赛道不被重判、
 * 标签同名按 40901 拒、质量分子按去重记录数计（不是问题条数）。
 */
@DisplayName("2.5.2 治理域内存替身（条件更新 · 三态 · 口径）")
class InMemoryRepositoryContractTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 30, 10, 0);

    @Nested
    @DisplayName("JobTitleRepository")
    class JobTitles {

        @Test
        @DisplayName("待归一队列只取未归一者，且受 limit 约束")
        void pendingQueue() {
            InMemoryJobTitleRepository repository = new InMemoryJobTitleRepository();
            JobTitle first = repository.insert("Java开发工程师", 1L);
            repository.insert("前端开发工程师", 1L);
            repository.confirmNormalization(first.id(), 100L, NormalizeMode.MANUAL, 9L, NOW);

            assertThat(repository.findPendingNormalize(null, 0, 10).items()).hasSize(1);
            assertThat(repository.findPendingNormalize(null, 0, 10).items().get(0).rawName()).isEqualTo("前端开发工程师");
        }

        @Test
        @DisplayName("重复确认返回 false 且不改写前一次的归一结果与留痕")
        void confirmIsConditionalUpdate() {
            InMemoryJobTitleRepository repository = new InMemoryJobTitleRepository();
            JobTitle title = repository.insert("Java开发工程师", 1L);

            assertThat(repository.confirmNormalization(title.id(), 100L, NormalizeMode.MANUAL, 9L, NOW)).isTrue();
            assertThat(repository.confirmNormalization(title.id(), 200L, NormalizeMode.MANUAL, 8L, NOW)).isFalse();

            JobTitle reloaded = repository.findById(title.id()).orElseThrow();
            assertThat(reloaded.stdPositionId()).isEqualTo(100L);
            assertThat(reloaded.normalizedBy()).isEqualTo(9L);
        }
    }

    @Nested
    @DisplayName("StandardPositionRepository")
    class StandardPositions {

        @Test
        @DisplayName("只判未判定的：已判定的返回 false，值与留痕不变")
        void aiJudgeIsIdempotent() {
            InMemoryStandardPositionRepository repository = new InMemoryStandardPositionRepository();
            StandardPosition position = repository.insert(position());

            assertThat(repository.updateAiRelated(position.id(), Boolean.FALSE,
                    "JD 无 AI 相关要求", new BigDecimal("0.82"))).isTrue();
            assertThat(repository.updateAiRelated(position.id(), Boolean.TRUE,
                    "第二次判定", new BigDecimal("0.99"))).isFalse();

            assertThat(repository.findById(position.id()).orElseThrow().aiRelated()).isFalse();
            assertThat(repository.basisOf(position.id())).contains("JD 无 AI 相关要求");
        }

        @Test
        @DisplayName("留 NULL 也是合法结果（置信度不足转人工），依据仍要留痕")
        void nullValueIsAllowedButBasisRequired() {
            InMemoryStandardPositionRepository repository = new InMemoryStandardPositionRepository();
            StandardPosition position = repository.insert(position());

            assertThat(repository.updateAiRelated(position.id(), null,
                    "置信度 0.42 不足 0.70，转人工", new BigDecimal("0.42"))).isTrue();
            assertThat(repository.findById(position.id()).orElseThrow().aiRelated()).isNull();
            assertThat(repository.confidenceOf(position.id())).contains(new BigDecimal("0.42"));
        }

        @Test
        @DisplayName("依据为空是编程错误，不是「合法空留痕」")
        void blankBasisRejected() {
            InMemoryStandardPositionRepository repository = new InMemoryStandardPositionRepository();
            StandardPosition position = repository.insert(position());

            assertThatThrownBy(() -> repository.updateAiRelated(position.id(), Boolean.TRUE, " ", null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("待判定批只含 aiRelated 为 NULL 的岗位")
        void pendingOnlyNull() {
            InMemoryStandardPositionRepository repository = new InMemoryStandardPositionRepository();
            StandardPosition pending = repository.insert(position());
            StandardPosition judged = repository.insert(position());
            repository.updateAiRelated(judged.id(), Boolean.TRUE, "已判定", BigDecimal.ONE);

            assertThat(repository.findPendingAiJudge(10)).extracting(StandardPosition::id)
                    .containsExactly(pending.id());
        }
    }

    @Nested
    @DisplayName("SkillTagRepository")
    class SkillTags {

        @Test
        @DisplayName("未映射的外部标签才进建议队列，课程标签与已映射的不进")
        void unmappedExternalOnly() {
            InMemorySkillTagRepository repository = new InMemorySkillTagRepository();
            SkillTag external = repository.insert(tag("Spring Boot", TagType.EXTERNAL));
            SkillTag alreadyMapped = repository.insert(tag("MyBatis", TagType.EXTERNAL));
            repository.insert(tag("Java Web", TagType.COURSE));
            repository.confirmMapping(alreadyMapped.id(), repository.findById(3L).orElseThrow().id(),
                    9L, NOW);

            assertThat(repository.findUnmappedExternal(0, 10).items()).extracting(SkillTag::id)
                    .containsExactly(external.id());
        }

        @Test
        @DisplayName("同名词（归一后）不建第二行：uk_tag_name_norm")
        void duplicateNameRejected() {
            InMemorySkillTagRepository repository = new InMemorySkillTagRepository();
            repository.insert(tag("Spring Boot", TagType.EXTERNAL));

            assertThatThrownBy(() -> repository.insert(tag(" spring   boot ", TagType.EXTERNAL)))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("映射确认是条件更新：第二次返回 false，原映射与确认人不变")
        void mappingIsConditional() {
            InMemorySkillTagRepository repository = new InMemorySkillTagRepository();
            SkillTag external = repository.insert(tag("Spring Boot", TagType.EXTERNAL));
            SkillTag course = repository.insert(tag("Java Web", TagType.COURSE));

            assertThat(repository.confirmMapping(external.id(), course.id(), 9L, NOW)).isTrue();
            assertThat(repository.confirmMapping(external.id(), course.id(), 8L, NOW)).isFalse();

            SkillTag reloaded = repository.findById(external.id()).orElseThrow();
            assertThat(reloaded.mappedToId()).isEqualTo(course.id());
            assertThat(reloaded.mapConfirmedBy()).isEqualTo(9L);
        }

        @Test
        @DisplayName("方向不可反转：课程标签映射到外部标签被领域规则拒（DC-06）")
        void reverseMappingRejected() {
            InMemorySkillTagRepository repository = new InMemorySkillTagRepository();
            SkillTag course = repository.insert(tag("Java Web", TagType.COURSE));
            SkillTag external = repository.insert(tag("Spring Boot", TagType.EXTERNAL));

            assertThatThrownBy(() -> repository.confirmMapping(course.id(), external.id(), 9L, NOW))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("候选只含课程标签；保存建议不写 mapped_to_id（AC-55）")
        void suggestionsAreNotMappings() {
            InMemorySkillTagRepository repository = new InMemorySkillTagRepository();
            SkillTag external = repository.insert(tag("SpringBoot2.x", TagType.EXTERNAL));
            SkillTag course = repository.insert(tag("Spring Boot", TagType.COURSE));

            assertThat(repository.findCourseTags(10)).extracting(SkillTag::id).containsExactly(course.id());
            repository.saveSuggestion(external.id(), course.id(), 0.9);

            assertThat(repository.suggestionOf(external.id())).isPresent();
            assertThat(repository.findById(external.id()).orElseThrow().isMapped()).isFalse();
            assertThat(repository.findUnmappedExternal(0, 10).items()).hasSize(1);
        }
    }

    @Nested
    @DisplayName("EnterpriseRepository")
    class Enterprises {

        @Test
        @DisplayName("track 为 null 是未判定，写入 null 被拒（不是「清空」）")
        void nullTrackRejected() {
            InMemoryEnterpriseRepository repository = new InMemoryEnterpriseRepository();
            Enterprise enterprise = repository.insert(enterprise());

            assertThatThrownBy(() -> repository.updateTrack(enterprise.id(), null, "判不出"))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(repository.findPendingTrack(10)).hasSize(1);
        }

        @Test
        @DisplayName("已有值不重判：第二次返回 false，原赛道与依据不变")
        void existingTrackIsNotOverwritten() {
            InMemoryEnterpriseRepository repository = new InMemoryEnterpriseRepository();
            Enterprise enterprise = repository.insert(enterprise());

            assertThat(repository.updateTrack(enterprise.id(), Track.DATA, "3 条数仓类 JD")).isTrue();
            assertThat(repository.updateTrack(enterprise.id(), Track.SOFTWARE, "重判")).isFalse();

            assertThat(repository.findById(enterprise.id()).orElseThrow().track()).isEqualTo(Track.DATA);
            assertThat(repository.reasonOf(enterprise.id())).contains("3 条数仓类 JD");
            assertThat(repository.findPendingTrack(10)).isEmpty();
        }
    }

    @Nested
    @DisplayName("DqIssueRepository")
    class DqIssues {

        @Test
        @DisplayName("台账只列未结案的；结案后从列表消失但仍可按 id 回溯")
        void openOnlyInLedger() {
            InMemoryDqIssueRepository repository = new InMemoryDqIssueRepository(10);
            DqIssue issue = issue(1L, QualityIssueType.MISSING, 100L, "headcount");
            repository.saveAll(List.of(issue));
            long issueId = repository.findOpen(10).get(0).id();

            repository.findById(issueId).orElseThrow().handle(9L, IssueStatus.HANDLED, "补录人数");

            assertThat(repository.findOpen(10)).isEmpty();
            assertThat(repository.findById(issueId)).isPresent();
        }

        @Test
        @DisplayName("评分分子按去重记录数：同记录缺 2 个字段只算 1 条")
        void numeratorCountsDistinctRecords() {
            InMemoryDqIssueRepository repository = new InMemoryDqIssueRepository(1000);
            repository.saveAll(List.of(
                    issue(1L, QualityIssueType.MISSING, 100L, "headcount"),
                    issue(1L, QualityIssueType.MISSING, 100L, "salaryMin"),
                    issue(1L, QualityIssueType.MISSING, 101L, "headcount"),
                    issue(1L, QualityIssueType.DUPLICATE, 102L, null)));

            QualityScorer.QualityCounts counts = repository.countQuality(1L);

            assertThat(counts.inspectedRecords()).isEqualTo(1000);
            assertThat(counts.missingRecords()).isEqualTo(2);
            assertThat(counts.duplicateRecords()).isEqualTo(1);
            assertThat(counts.anomalyRecords()).isZero();
        }

        @Test
        @DisplayName("按任务隔离：别的任务的问题不计入本任务分母之外的分子")
        void countsAreScopedByTask() {
            InMemoryDqIssueRepository repository = new InMemoryDqIssueRepository(50);
            repository.saveAll(List.of(
                    issue(1L, QualityIssueType.MISSING, 100L, "headcount"),
                    issue(2L, QualityIssueType.MISSING, 200L, "headcount")));

            assertThat(repository.countQuality(1L).missingRecords()).isEqualTo(1);
            assertThat(repository.countQuality(2L).missingRecords()).isEqualTo(1);
        }

        @Test
        @DisplayName("下钻：同记录缺 3 个字段只出 1 个 id，条数等于分子")
        void affectedRecordIdsMatchNumerator() {
            InMemoryDqIssueRepository repository = new InMemoryDqIssueRepository(1000);
            repository.saveAll(List.of(
                    issue(1L, QualityIssueType.MISSING, 100L, "headcount"),
                    issue(1L, QualityIssueType.MISSING, 100L, "salaryMin"),
                    issue(1L, QualityIssueType.MISSING, 100L, "education"),
                    issue(1L, QualityIssueType.MISSING, 101L, "headcount")));

            List<Long> ids = repository.findAffectedRecordIds(1L, QualityIssueType.MISSING);

            assertThat(ids).containsExactly(100L, 101L);
            assertThat(ids).as("下钻条数必须等于分子，否则用户数出来的行数对不上")
                    .hasSize(repository.countQuality(1L).missingRecords());
        }

        @Test
        @DisplayName("命中数按 rule_id 计：别的规则与人工发现（rule_id 为空）都不计入")
        void countByRuleIsScopedToRule() {
            InMemoryDqIssueRepository repository = new InMemoryDqIssueRepository(100);
            repository.saveAll(List.of(
                    new DqIssue(null, null, 3L, QualityIssueType.MISSING, "job_post", 100L,
                            "workCity", "命中清洗规则", null, "南京"),
                    new DqIssue(null, null, 3L, QualityIssueType.ABNORMAL, "job_post", null,
                            "headcount", "命中清洗规则", "0", null),
                    new DqIssue(null, null, 4L, QualityIssueType.MISSING, "job_post", 101L,
                            "workCity", "命中清洗规则", null, "南京"),
                    issue(1L, QualityIssueType.MISSING, 102L, "headcount")));

            assertThat(repository.countByRule(3L)).isEqualTo(2);
            assertThat(repository.countByRule(4L)).isEqualTo(1);
            assertThat(repository.countByRule(99L)).isZero();
        }
    }

    @Nested
    @DisplayName("JobPostQuery")
    class JobPosts {

        @Test
        @DisplayName("同 id 只返回一次、按入参顺序：AC-08「同帖 5 采」不得被数成 5 条记录")
        void sameIdReturnedOnceInInputOrder() {
            InMemoryJobPostQuery query = new InMemoryJobPostQuery();
            query.insert(post(2L, "https://jobs.example.com/post/2"));
            query.insert(post(1L, "https://jobs.example.com/post/1"));

            List<PostRecord> found = query.findByIds(List.of(2L, 1L, 2L, 1L, 2L));

            assertThat(found).extracting(PostRecord::id).containsExactly(2L, 1L);
        }

        @Test
        @DisplayName("不存在的 id 忽略：入库失败行没有 post_id，不该让整批检测失败")
        void missingIdsAreIgnored() {
            InMemoryJobPostQuery query = new InMemoryJobPostQuery();
            query.insert(post(1L, "https://jobs.example.com/post/1"));

            assertThat(query.findByIds(List.of(1L, 404L))).extracting(PostRecord::id).containsExactly(1L);
            assertThat(query.findById(404L)).isEmpty();
        }
    }

    @Nested
    @DisplayName("CleaningRuleRepository")
    class CleaningRules {

        @Test
        @DisplayName("按类型取启用规则、按 id 升序：停用的不参与检测")
        void enabledRulesOfTypeInIdOrder() {
            InMemoryCleaningRuleRepository repository = new InMemoryCleaningRuleRepository();
            repository.insert(rule("异常-人数为 0", RuleType.ABNORMAL, true));
            repository.insert(rule("异常-已停用", RuleType.ABNORMAL, false));
            repository.insert(rule("缺失-人数为空", RuleType.MISSING, true));

            assertThat(repository.findEnabled(RuleType.ABNORMAL))
                    .extracting(CleaningRule::ruleName)
                    .containsExactly("异常-人数为 0");
            assertThat(repository.findEnabled(RuleType.MISSING)).hasSize(1);
        }

        @Test
        @DisplayName("停用不等于查不到：findById 仍可取回，由服务翻译成 40901")
        void disabledRuleStillFoundById() {
            InMemoryCleaningRuleRepository repository = new InMemoryCleaningRuleRepository();
            CleaningRule disabled = repository.insert(rule("已停用", RuleType.CLEANING, false));

            assertThat(repository.findById(disabled.id())).contains(disabled);
        }
    }

    // ---------------------------------------------------------------- fixtures

    private static StandardPosition position() {
        return new StandardPosition(null, "Java开发工程师", PositionCategory.SOFTWARE, null,
                PositionStatus.ACTIVE, PositionCreatedSource.SYSTEM_BASELINE);
    }

    private static SkillTag tag(String name, TagType type) {
        return new SkillTag(null, name, type, TagDimension.SKILL, TagCreatedSource.MANUAL);
    }

    private static Enterprise enterprise() {
        return new Enterprise(null, "某数仓科技有限公司", null, Province.JIANGSU, "南京", null,
                NOW.minusDays(30), SourceChannel.TEMPLATE_IMPORT);
    }

    private static DqIssue issue(long taskId, QualityIssueType type, long recordId, String fieldName) {
        return new DqIssue(null, taskId, null, type, "job_post", recordId, fieldName,
                "问题描述", null, null);
    }

    private static PostRecord post(long id, String sourceUrl) {
        return new PostRecord(id, 10L, SourceChannel.RECRUITMENT_PLATFORM, sourceUrl, null,
                NOW.minusDays(3), NOW.minusDays(1),
                "南京某科技有限公司", "Java 开发工程师", "南京",
                3, 15, 25, EducationLevel.BACHELOR, ExperienceLevel.ONE_TO_THREE_YEARS, 1);
    }

    private static CleaningRule rule(String name, RuleType type, boolean enabled) {
        boolean cleaning = type == RuleType.CLEANING;
        return new CleaningRule(null, name, type, "job_post",
                cleaning ? "workCity" : "headcount",
                cleaning ? "workCity IS NULL" : "headcount IS NULL",
                cleaning ? RuleAction.REPLACE : RuleAction.MARK,
                cleaning ? "南京" : null, enabled, 1L);
    }
}
