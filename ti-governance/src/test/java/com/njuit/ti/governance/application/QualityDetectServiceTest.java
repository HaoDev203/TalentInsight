package com.njuit.ti.governance.application;

import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.common.enums.RuleAction;
import com.njuit.ti.common.enums.RuleType;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.governance.domain.CleaningRule;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.PostRecord;
import com.njuit.ti.governance.domain.repository.InMemoryCleaningRuleRepository;
import com.njuit.ti.governance.domain.repository.InMemoryDqIssueRepository;
import com.njuit.ti.governance.domain.repository.InMemoryJobPostQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 3.2.3：三类检测齐备（AC-07/AC-08/AC-09 · REQ-06 · SCN-02）。
 *
 * <p><b>三个检测器为什么必须独立。</b>三者的判定对象不同：缺失看**字段是否为空**、重复看
 * **来源键是否撞车**、异常看**配置的规则是否命中**。合成一个 {@code if} 长链后，任一条口径变动
 * 都会波及另外两条，而三者的验收条件（AC-07/08/09）互不相关。故各自成类，服务只负责编排与落库。
 *
 * <p><b>本类钉住的四件事：</b>
 * <ol>
 *   <li>AC-07：同企业同月同岗 3 个不同帖 → 3 个独立帖，<b>不判重复</b>（判重只看来源键）；</li>
 *   <li>AC-08：同帖采 5 次（同 id 传 5 次）→ <b>1 帖 1 记录</b>，统计只计一次；</li>
 *   <li>AC-09：10 条里 4 条缺关键字段 → 4 条全检出，并<b>逐条列出字段名</b>；</li>
 *   <li>检测结果落台账（3.2.8 的评分与 3.2.10 的台账都从这里取数），且问题指向具体记录。</li>
 * </ol>
 */
@DisplayName("3.2.3 数据质量检测（AC-07/AC-08/AC-09 · REQ-06）")
class QualityDetectServiceTest {

    private static final long TASK = 7L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 30, 10, 0);

    private InMemoryJobPostQuery posts;
    private InMemoryDqIssueRepository issues;
    private InMemoryCleaningRuleRepository rules;
    private QualityDetectService service;

    private Map<String, Long> baseline;

    @BeforeEach
    void setUp() {
        posts = new InMemoryJobPostQuery();
        issues = new InMemoryDqIssueRepository(10);
        rules = new InMemoryCleaningRuleRepository();
        baseline = BaselineRules.install(rules);
        service = new QualityDetectService(posts, issues, rules);
    }

    @Nested
    @DisplayName("缺失检测（AC-09）")
    class Missing {

        @Test
        @DisplayName("10 条里 4 条缺关键字段 → 4 条全检出，并逐条列出字段名")
        void detectsAllFourMissingRecordsWithFieldNames() {
            for (long id = 1; id <= 6; id++) {
                posts.insert(post(id, "https://jobs.example.com/post/" + id).build());
            }
            posts.insert(post(7L, "https://jobs.example.com/post/7").headcount(null).build());
            posts.insert(post(8L, "https://jobs.example.com/post/8").salary(null, null).build());
            posts.insert(post(9L, "https://jobs.example.com/post/9")
                    .education(EducationLevel.UNMARKED).build());
            posts.insert(post(10L, "https://jobs.example.com/post/10")
                    .experience(ExperienceLevel.UNMARKED).build());

            QualityDetectService.DetectionReport report = service.detect(TASK, ids(1, 10));

            assertThat(report.inspectedRecords()).isEqualTo(10);
            assertThat(report.issuesOf(QualityIssueType.MISSING))
                    .extracting(DqIssue::fieldName)
                    .containsExactly("headcount", "salaryMin", "education", "experience");
            assertThat(report.issuesOf(QualityIssueType.MISSING))
                    .extracting(DqIssue::recordId)
                    .containsExactly(7L, 8L, 9L, 10L);
        }

        @Test
        @DisplayName("字段齐全 → 一条缺失问题都不报（不为了「有产出」而硬凑）")
        void noIssuesWhenAllFieldsPresent() {
            posts.insert(post(1L, "https://jobs.example.com/post/1").build());

            assertThat(service.detect(TASK, List.of(1L)).issuesOf(QualityIssueType.MISSING)).isEmpty();
        }

        @Test
        @DisplayName("同一条记录缺 3 个字段 → 3 条问题、1 条记录（下钻按记录去重，3.2.7 已钉）")
        void oneRecordWithThreeMissingFieldsYieldsThreeIssues() {
            posts.insert(post(1L, "https://jobs.example.com/post/1")
                    .headcount(null).salary(null, null)
                    .education(EducationLevel.UNMARKED).build());

            QualityDetectService.DetectionReport report = service.detect(TASK, List.of(1L));

            assertThat(report.issuesOf(QualityIssueType.MISSING)).hasSize(3);
            assertThat(issues.findAffectedRecordIds(TASK, QualityIssueType.MISSING)).containsExactly(1L);
        }
    }

    @Nested
    @DisplayName("重复检测（AC-07 / AC-08）")
    class Duplicate {

        @Test
        @DisplayName("AC-07：同企业同月同岗 3 个不同链接 → 3 个独立帖，不判重复")
        void threeDistinctPostsInSameMonthAreNotDuplicates() {
            posts.insert(post(1L, "https://jobs.example.com/post/1").build());
            posts.insert(post(2L, "https://jobs.example.com/post/2").build());
            posts.insert(post(3L, "https://jobs.example.com/post/3").build());

            QualityDetectService.DetectionReport report = service.detect(TASK, List.of(1L, 2L, 3L));

            assertThat(report.inspectedRecords()).isEqualTo(3);
            assertThat(report.issuesOf(QualityIssueType.DUPLICATE)).isEmpty();
        }

        @Test
        @DisplayName("AC-08：同帖采 5 次（同 id 传 5 次）→ 1 帖 1 记录，统计只计一次")
        void fiveCollectionsOfSamePostCountOnce() {
            posts.insert(post(1L, "https://jobs.example.com/post/1").build());

            QualityDetectService.DetectionReport report =
                    service.detect(TASK, List.of(1L, 1L, 1L, 1L, 1L));

            assertThat(report.inspectedRecords()).isEqualTo(1);
            assertThat(report.issuesOf(QualityIssueType.DUPLICATE)).isEmpty();
        }

        @Test
        @DisplayName("两条记录撞同一来源键 → 1 条重复问题，record_id 为空（指向保留帖，不进评分分子）")
        void sameSourceKeyYieldsOneDuplicateIssueWithoutRecordId() {
            posts.insert(post(1L, "https://jobs.example.com/post/1").build());
            posts.insert(post(2L, "https://jobs.example.com/post/1#apply").build());

            List<DqIssue> duplicates =
                    service.detect(TASK, List.of(1L, 2L)).issuesOf(QualityIssueType.DUPLICATE);

            assertThat(duplicates).hasSize(1);
            assertThat(duplicates.get(0).recordId()).isNull();
            assertThat(duplicates.get(0).description()).contains("#1").contains("#2");
            assertThat(issues.countQuality(TASK).duplicateRecords()).isZero();
        }
    }

    @Nested
    @DisplayName("异常检测（规则驱动）")
    class Abnormal {

        @Test
        @DisplayName("没有异常规则 → 不报异常（检测不猜业务口径，异常一律来自配置）")
        void noRulesMeansNoAbnormalIssues() {
            posts.insert(post(1L, "https://jobs.example.com/post/1").workCity("未知").build());

            assertThat(service.detect(TASK, List.of(1L)).issuesOf(QualityIssueType.ABNORMAL)).isEmpty();
        }

        @Test
        @DisplayName("命中异常规则 → 1 条问题，带规则 id、字段名与异常前值")
        void matchedRuleYieldsAbnormalIssue() {
            CleaningRule rule = rules.insert(abnormalRule("城市缺失占位", "workCity = '未知'", "workCity"));
            posts.insert(post(1L, "https://jobs.example.com/post/1").workCity("未知").build());

            List<DqIssue> abnormal =
                    service.detect(TASK, List.of(1L)).issuesOf(QualityIssueType.ABNORMAL);

            assertThat(abnormal).hasSize(1);
            assertThat(abnormal.get(0).ruleId()).isEqualTo(rule.id());
            assertThat(abnormal.get(0).fieldName()).isEqualTo("workCity");
            assertThat(abnormal.get(0).beforeValue()).isEqualTo("未知");
            assertThat(abnormal.get(0).afterValue())
                    .as("检测只报问题，不改值；改值属清洗（3.2.6）")
                    .isNull();
        }

        @Test
        @DisplayName("条件不命中 → 不报；停用的规则不参与")
        void unmatchedOrDisabledRulesAreSkipped() {
            rules.insert(abnormalRule("城市占位（未命中）", "workCity = '未知'", "workCity"));
            CleaningRule disabled = abnormalRule("城市占位（已停用）", "workCity = '南京'", "workCity");
            rules.insert(new CleaningRule(null, disabled.ruleName(), disabled.ruleType(),
                    disabled.targetTable(), disabled.targetField(), disabled.conditionExpr(),
                    disabled.action(), disabled.replacement(), false, 1L));
            posts.insert(post(1L, "https://jobs.example.com/post/1").workCity("南京").build());

            assertThat(service.detect(TASK, List.of(1L)).issuesOf(QualityIssueType.ABNORMAL)).isEmpty();
        }
    }

    @Nested
    @DisplayName("规则驱动（P-47 裁决 A：口径从代码常量搬进 dq_rule）")
    class RuleDriven {

        @Test
        @DisplayName("没有任何规则 → 三类检测全不报（口径来自配置，不内置在代码里）")
        void noRulesMeansNoDetection() {
            QualityDetectService bare =
                    new QualityDetectService(posts, issues, new InMemoryCleaningRuleRepository());
            posts.insert(post(1L, "https://jobs.example.com/post/1")
                    .headcount(null).salary(null, null)
                    .education(EducationLevel.UNMARKED).experience(ExperienceLevel.UNMARKED).build());
            posts.insert(post(2L, "https://jobs.example.com/post/1").build());

            QualityDetectService.DetectionReport report = bare.detect(TASK, List.of(1L, 2L));

            assertThat(report.issues()).as("没有规则就没有检出：不猜业务口径").isEmpty();
        }

        @Test
        @DisplayName("缺失规则缺席而重复规则在场 → 只报重复（两条口径互相独立，不互相兜底）")
        void detectorsReadTheirOwnRuleType() {
            InMemoryCleaningRuleRepository duplicateOnly = new InMemoryCleaningRuleRepository();
            BaselineRules.installDuplicateOnly(duplicateOnly);
            QualityDetectService partial = new QualityDetectService(posts, issues, duplicateOnly);
            posts.insert(post(1L, "https://jobs.example.com/post/1").headcount(null).build());
            posts.insert(post(2L, "https://jobs.example.com/post/1").build());

            QualityDetectService.DetectionReport report = partial.detect(TASK, List.of(1L, 2L));

            assertThat(report.issuesOf(QualityIssueType.MISSING)).isEmpty();
            assertThat(report.issuesOf(QualityIssueType.DUPLICATE)).hasSize(1);
        }

        @Test
        @DisplayName("缺失问题带 rule_id 与字段名：NULL 不再冒充「人工发现」")
        void missingIssuesCarryRuleId() {
            posts.insert(post(1L, "https://jobs.example.com/post/1").headcount(null).build());

            List<DqIssue> missing =
                    service.detect(TASK, List.of(1L)).issuesOf(QualityIssueType.MISSING);

            assertThat(missing).hasSize(1);
            assertThat(missing.get(0).ruleId()).isEqualTo(baseline.get("headcount"));
            assertThat(missing.get(0).fieldName()).isEqualTo("headcount");
            assertThat(missing.get(0).description()).contains("缺失检测·招聘人数");
        }

        @Test
        @DisplayName("重复问题带 rule_id：命中数可按规则统计（AC-10）")
        void duplicateIssuesCarryRuleId() {
            posts.insert(post(1L, "https://jobs.example.com/post/1").build());
            posts.insert(post(2L, "https://jobs.example.com/post/1").build());

            List<DqIssue> duplicates =
                    service.detect(TASK, List.of(1L, 2L)).issuesOf(QualityIssueType.DUPLICATE);

            assertThat(duplicates).hasSize(1);
            assertThat(duplicates.get(0).ruleId()).isEqualTo(baseline.get(BaselineRules.DUPLICATE));
        }

        @Test
        @DisplayName("重复规则停用 → 不做重复检测：规则是唯一开关，停用即失效")
        void disabledDuplicateRuleDisablesDedup() {
            InMemoryCleaningRuleRepository disabled = new InMemoryCleaningRuleRepository();
            disabled.insert(new CleaningRule(null, "重复检测·来源键", RuleType.DUPLICATE, "job_post",
                    null, "sourceUrl != ''", RuleAction.MARK, null, false, 1L));
            QualityDetectService off = new QualityDetectService(posts, issues, disabled);
            posts.insert(post(1L, "https://jobs.example.com/post/1").build());
            posts.insert(post(2L, "https://jobs.example.com/post/1").build());

            assertThat(off.detect(TASK, List.of(1L, 2L)).issuesOf(QualityIssueType.DUPLICATE)).isEmpty();
        }
    }

    @Nested
    @DisplayName("编排与落库")
    class Orchestration {

        @Test
        @DisplayName("三类问题同时存在时互不吞并，检测结果全部落台账")
        void threeDetectorsProduceIndependentIssues() {
            rules.insert(abnormalRule("城市缺失占位", "workCity = '未知'", "workCity"));
            posts.insert(post(1L, "https://jobs.example.com/post/1").headcount(null).workCity("未知").build());
            posts.insert(post(2L, "https://jobs.example.com/post/1").build());
            posts.insert(post(3L, "https://jobs.example.com/post/3").build());

            QualityDetectService.DetectionReport report = service.detect(TASK, List.of(1L, 2L, 3L));

            assertThat(report.missingCount()).isEqualTo(1);
            assertThat(report.duplicateCount()).isEqualTo(1);
            assertThat(report.abnormalCount()).isEqualTo(1);
            assertThat(issues.findOpen(10)).hasSize(3);
            assertThat(issues.findOpen(10)).allMatch(issue -> issue.taskId() == TASK);
        }

        @Test
        @DisplayName("空批次 → 0 条、0 记录，不抛异常（整批拒收后批次里本就没有帖子）")
        void emptyBatchIsNotAnError() {
            QualityDetectService.DetectionReport report = service.detect(TASK, List.of());

            assertThat(report.inspectedRecords()).isZero();
            assertThat(report.issues()).isEmpty();
            assertThat(issues.findOpen(10)).isEmpty();
        }

        @Test
        @DisplayName("任务号非正 → 40001；id 集合为 null → IAE（编程错误）")
        void rejectsInvalidArguments() {
            assertThatThrownBy(() -> service.detect(0, List.of(1L)))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.PARAM_INVALID);

            assertThatThrownBy(() -> service.detect(TASK, null))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    // ---------------------------------------------------------------- fixtures

    private static List<Long> ids(long from, long to) {
        return LongStream.rangeClosed(from, to).boxed().toList();
    }

    private static CleaningRule abnormalRule(String name, String condition, String targetField) {
        return new CleaningRule(null, name, RuleType.ABNORMAL, "job_post", targetField, condition,
                RuleAction.MARK, null, true, 1L);
    }

    private static Post post(long id, String sourceUrl) {
        return new Post(id, sourceUrl);
    }

    /** 帖的构造助手：链式改一列后 {@code build()}，避免每个用例都写 16 个参数。 */
    private static final class Post {

        private Long id;
        private final String sourceUrl;
        private Integer headcount = 3;
        private Integer salaryMin = 15;
        private Integer salaryMax = 25;
        private EducationLevel education = EducationLevel.BACHELOR;
        private ExperienceLevel experience = ExperienceLevel.ONE_TO_THREE_YEARS;
        private String workCity = "南京";

        private Post(long id, String sourceUrl) {
            this.id = id;
            this.sourceUrl = sourceUrl;
        }

        Post headcount(Integer value) {
            this.headcount = value;
            return this;
        }

        Post salary(Integer min, Integer max) {
            this.salaryMin = min;
            this.salaryMax = max;
            return this;
        }

        Post education(EducationLevel value) {
            this.education = value;
            return this;
        }

        Post experience(ExperienceLevel value) {
            this.experience = value;
            return this;
        }

        Post workCity(String value) {
            this.workCity = value;
            return this;
        }

        PostRecord build() {
            return new PostRecord(id, 10L, SourceChannel.RECRUITMENT_PLATFORM, sourceUrl, null,
                    NOW.minusDays(3), NOW.minusDays(1),
                    "南京某科技有限公司", "Java 开发工程师", workCity,
                    headcount, salaryMin, salaryMax, education, experience, 1);
        }
    }
}
