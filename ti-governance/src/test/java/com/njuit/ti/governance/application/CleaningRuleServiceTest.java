package com.njuit.ti.governance.application;

import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.common.enums.RuleAction;
import com.njuit.ti.common.enums.RuleType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.governance.domain.CleaningRule;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.repository.InMemoryCleaningRuleRepository;
import com.njuit.ti.governance.domain.repository.InMemoryDqIssueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 3.2.5：清洗规则执行（AC-10 · REQ-07 · spec B.3/B.4）。
 *
 * <p>三条判据：① 执行只改目标字段、不动 `rawName` 等留痕字段；② 前后逐字段对照可回退；
 * ③ 命中数可查。
 *
 * <p><b>为什么「不动留痕字段」要当判据。</b>spec B.3 对职位名称原文写的是「原样保留不做改写」——
 * 它是归一错误的唯一追溯依据（`rawName`），来源三要素（渠道、链接、采集时间）同理是 BI-01 的
 * 溯源基础。清洗若能把它们改掉，「这条数据从哪来」就再也答不上来，而界面上看不出任何异常。
 * 故这些列由服务在**入口**拒收（40001），不是靠「规则配的时候别配错」。
 *
 * <p><b>命中数的落库口径尚未裁决（P-46）。</b>`dq_issue.issue_type` 的 CHECK（CK-47）只有
 * 缺失/重复/异常三值，而 `dq_rule.rule_type` 有第四个值「清洗」。清洗命中该记成哪一类没有上游依据，
 * 故本类**只把命中数与前后对照随执行结果返回**（本次「可查」），不写台账；口径定下后补落库。
 */
@DisplayName("3.2.5 清洗规则执行（AC-10 · REQ-07）")
class CleaningRuleServiceTest {

    private InMemoryCleaningRuleRepository rules;
    private InMemoryDqIssueRepository issues;
    private CleaningRuleService service;

    @BeforeEach
    void setUp() {
        rules = new InMemoryCleaningRuleRepository();
        issues = new InMemoryDqIssueRepository(100);
        service = new CleaningRuleService(rules, issues);
    }

    @Nested
    @DisplayName("只改目标字段、不动留痕字段")
    class FieldScope {

        @Test
        @DisplayName("命中行只改 workCity；职位/企业名称原文与来源三要素逐字段不变")
        void onlyTargetFieldChanges() {
            CleaningRule rule = rules.insert(replaceCity("城市补全", "南京"));
            Map<String, String> row = row();

            CleaningRuleService.CleaningOutcome outcome = service.execute(rule.id(), List.of(row));
            Map<String, String> cleaned = outcome.rows().get(0);

            assertThat(cleaned.get("workCity")).isEqualTo("南京");
            assertThat(cleaned.get("titleNameRaw")).isEqualTo(row.get("titleNameRaw"));
            assertThat(cleaned.get("enterpriseNameRaw")).isEqualTo(row.get("enterpriseNameRaw"));
            assertThat(cleaned.get("sourceUrl")).isEqualTo(row.get("sourceUrl"));
            assertThat(cleaned.get("collectTime")).isEqualTo(row.get("collectTime"));
        }

        @Test
        @DisplayName("条件不命中的行原样保留，不因为「执行过规则」而被改写")
        void unmatchedRowsUntouched() {
            CleaningRule rule = rules.insert(replaceCity("城市补全", "南京"));
            Map<String, String> matched = row();
            Map<String, String> other = row();
            other.put("workCity", "苏州");

            CleaningRuleService.CleaningOutcome outcome = service.execute(rule.id(), List.of(matched, other));

            assertThat(outcome.hitCount()).isEqualTo(1);
            assertThat(outcome.rows().get(1)).isEqualTo(other);
        }

        @Test
        @DisplayName("不就地改入参：调用方手里的行仍是清洗前的值（原行还要用于写 before_value）")
        void inputRowsAreNotMutated() {
            CleaningRule rule = rules.insert(replaceCity("城市补全", "南京"));
            Map<String, String> row = row();
            Map<String, String> snapshot = new LinkedHashMap<>(row);

            service.execute(rule.id(), List.of(row));

            assertThat(row).isEqualTo(snapshot);
        }
    }

    @Nested
    @DisplayName("前后对照可回退")
    class Reversible {

        @Test
        @DisplayName("整批回退：revertAll() 逐行逐字段等于执行前的数据")
        void revertAllRestoresOriginalRows() {
            CleaningRule rule = rules.insert(replaceCity("城市补全", "南京"));
            List<Map<String, String>> originals = List.of(row(), row(), row());
            originals.get(1).put("workCity", "苏州");

            CleaningRuleService.CleaningOutcome outcome = service.execute(rule.id(), originals);

            assertThat(outcome.hitCount()).isEqualTo(2);
            assertThat(outcome.revertAll()).isEqualTo(originals);
        }

        @Test
        @DisplayName("单条回退：CleaningDiff 反向应用后恢复原值（含「清成空值」这种变化）")
        void singleDiffCanBeReverted() {
            CleaningRule blank = rules.insert(new CleaningRule(null, "人数清空", RuleType.CLEANING, "job_post",
                    "headcount", "headcount = '0'", RuleAction.BLANK, null, true, 1L));
            Map<String, String> row = row();
            row.put("headcount", "0");

            CleaningRuleService.CleaningOutcome outcome = service.execute(blank.id(), List.of(row));
            Map<String, String> cleaned = outcome.rows().get(0);
            assertThat(cleaned.get("headcount")).isNull();

            assertThat(outcome.hits().get(0).diff().revert(cleaned)).isEqualTo(row);
        }
    }

    @Nested
    @DisplayName("命中数可查")
    class HitCount {

        @Test
        @DisplayName("命中数 = 命中行数；标记类动作命中但值未变，changedCount 单独给出")
        void hitCountAndChangedCountDiffer() {
            CleaningRule mark = rules.insert(new CleaningRule(null, "标记未标注城市", RuleType.CLEANING,
                    "job_post", "workCity", "workCity = '未知'", RuleAction.MARK, null, true, 1L));
            Map<String, String> unknown = row();
            unknown.put("workCity", "未知");

            CleaningRuleService.CleaningOutcome outcome =
                    service.execute(mark.id(), List.of(unknown, row()));

            assertThat(outcome.hitCount()).as("命中数回答「规则选中了几行」").isEqualTo(1);
            assertThat(outcome.changedCount()).as("标记不改值，故变化数为 0").isZero();
            assertThat(outcome.rows().get(0).get("workCity")).isEqualTo("未知");
        }
    }

    @Nested
    @DisplayName("台账落库（P-46 裁决 A：issue_type 由修复前值派生）")
    class Ledger {

        @Test
        @DisplayName("命中即写台账：一命中一行，rule_id 指向规则，before/after 成对")
        void hitsAreWrittenToLedger() {
            CleaningRule rule = rules.insert(replaceCity("城市补全", "南京"));

            service.execute(rule.id(), List.of(row()));

            List<DqIssue> ledger = issues.findOpen(10);
            assertThat(ledger).hasSize(1);
            DqIssue issue = ledger.get(0);
            assertThat(issue.ruleId()).as("规则命中必须带 rule_id，NULL 的语义是「人工发现」")
                    .isEqualTo(rule.id());
            assertThat(issue.fieldName()).isEqualTo("workCity");
            assertThat(issue.beforeValue()).isNull();
            assertThat(issue.afterValue()).isEqualTo("南京");
            assertThat(issue.taskId()).as("清洗不属任何导入批次，不得混进某批次的质量评分").isNull();
        }

        @Test
        @DisplayName("命中数可按 rule_id 查（AC-10 的 GROUP BY rule_id COUNT(*)）")
        void hitCountIsQueryableByRule() {
            CleaningRule rule = rules.insert(replaceCity("城市补全", "南京"));
            Map<String, String> other = row();
            other.put("workCity", "苏州");

            service.execute(rule.id(), List.of(row(), row(), other));

            assertThat(issues.countByRule(rule.id())).isEqualTo(2);
        }

        @Test
        @DisplayName("未命中不写台账：执行过不等于有命中")
        void noHitWritesNothing() {
            CleaningRule rule = rules.insert(replaceCity("城市补全", "南京"));
            Map<String, String> filled = row();
            filled.put("workCity", "南京");

            service.execute(rule.id(), List.of(filled));

            assertThat(issues.findOpen(10)).isEmpty();
            assertThat(issues.countByRule(rule.id())).isZero();
        }

        @Test
        @DisplayName("issue_type 派生：空值/「未标注」→ 缺失，其余 → 异常（CK-47 只有三值）")
        void issueTypeIsDerivedFromBeforeValue() {
            CleaningRule blankHeadcount = rules.insert(new CleaningRule(null, "人数清空", RuleType.CLEANING,
                    "job_post", "headcount", "headcount = '0'", RuleAction.BLANK, null, true, 1L));
            Map<String, String> zero = row();
            zero.put("headcount", "0");
            service.execute(blankHeadcount.id(), List.of(zero));

            service.execute(rules.insert(replaceCity("城市补全", "南京")).id(), List.of(row()));

            CleaningRule fillEducation = rules.insert(new CleaningRule(null, "学历补全", RuleType.CLEANING,
                    "job_post", "education", "education = '未标注'", RuleAction.REPLACE, "本科", true, 1L));
            Map<String, String> unmarked = row();
            unmarked.put("education", "未标注");
            service.execute(fillEducation.id(), List.of(unmarked));

            assertThat(issues.findOpen(10))
                    .as("「0 人」是异常不是缺失（数值列缺失记 NULL）；空值与「未标注」才是缺失")
                    .extracting(DqIssue::issueType)
                    .containsExactly(QualityIssueType.ABNORMAL, QualityIssueType.MISSING,
                            QualityIssueType.MISSING);
        }
    }

    @Nested
    @DisplayName("入口守卫")
    class Guards {

        @Test
        @DisplayName("目标字段是留痕字段 → 40001（rawName 原样保留、来源三要素不可改写）")
        void traceFieldsCannotBeCleaned() {
            for (String field : List.of("rawName", "titleNameRaw", "enterpriseNameRaw",
                    "sourceUrl", "externalNo", "collectTime")) {
                CleaningRule rule = rules.insert(new CleaningRule(null, "改 " + field, RuleType.CLEANING,
                        "job_post", field, "workCity IS NULL", RuleAction.REPLACE, "x", true, 1L));

                assertThatThrownBy(() -> service.execute(rule.id(), List.of(row())))
                        .as("字段「%s」不得被清洗规则改写", field)
                        .isInstanceOf(BusinessException.class)
                        .extracting(e -> ((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID);
            }
        }

        @Test
        @DisplayName("规则不存在 / 已停用 / 非清洗类型 → 40001 或 40901，不静默执行")
        void invalidRulesAreRejected() {
            assertThatThrownBy(() -> service.execute(404L, List.of(row())))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.PARAM_INVALID);

            CleaningRule disabled = rules.insert(new CleaningRule(null, "已停用", RuleType.CLEANING,
                    "job_post", "workCity", "workCity IS NULL", RuleAction.REPLACE, "南京", false, 1L));
            assertThatThrownBy(() -> service.execute(disabled.id(), List.of(row())))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.STATE_CONFLICT);

            CleaningRule abnormal = rules.insert(new CleaningRule(null, "异常规则", RuleType.ABNORMAL,
                    "job_post", "workCity", "workCity IS NULL", RuleAction.MARK, null, true, 1L));
            assertThatThrownBy(() -> service.execute(abnormal.id(), List.of(row())))
                    .as("检测类规则由检测器报告问题，不能当清洗规则执行")
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.PARAM_INVALID);
        }

        @Test
        @DisplayName("条件表达式非法 / 条件字段不在数据列中 → 40001（写错列名不能静默变成「永不命中」）")
        void invalidConditionRejected() {
            CleaningRule andRule = rules.insert(new CleaningRule(null, "组合条件", RuleType.CLEANING,
                    "job_post", "workCity", "headcount IS NULL AND workCity='未知'",
                    RuleAction.REPLACE, "南京", true, 1L));
            assertThatThrownBy(() -> service.execute(andRule.id(), List.of(row())))
                    .isInstanceOf(BusinessException.class);

            CleaningRule typo = rules.insert(new CleaningRule(null, "列名写错", RuleType.CLEANING,
                    "job_post", "workCity", "workCtiy IS NULL", RuleAction.REPLACE, "南京", true, 1L));
            assertThatThrownBy(() -> service.execute(typo.id(), List.of(row())))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("workCtiy");
        }

        @Test
        @DisplayName("空数据行 → 0 命中，不抛异常（存量清洗时可能筛出 0 行）")
        void emptyRowsYieldNoHits() {
            CleaningRule rule = rules.insert(replaceCity("城市补全", "南京"));

            CleaningRuleService.CleaningOutcome outcome = service.execute(rule.id(), List.of());

            assertThat(outcome.hitCount()).isZero();
            assertThat(outcome.rows()).isEmpty();
            assertThat(outcome.revertAll()).isEmpty();
        }
    }

    // ---------------------------------------------------------------- fixtures

    private static CleaningRule replaceCity(String name, String city) {
        return new CleaningRule(null, name, RuleType.CLEANING, "job_post", "workCity",
                "workCity IS NULL", RuleAction.REPLACE, city, true, 1L);
    }

    private static Map<String, String> row() {
        Map<String, String> row = new LinkedHashMap<>();
        row.put("enterpriseNameRaw", "南京某科技有限公司");
        row.put("titleNameRaw", "Java 开发工程师");
        row.put("workCity", null);
        row.put("headcount", "3");
        row.put("education", "本科");
        row.put("sourceUrl", "https://jobs.example.com/post/1");
        row.put("collectTime", "2026-11-29 10:00:00");
        return row;
    }
}
