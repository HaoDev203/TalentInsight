package com.njuit.ti.governance.application;

import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.common.enums.RuleType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.governance.domain.CleaningDiff;
import com.njuit.ti.governance.domain.CleaningRule;
import com.njuit.ti.governance.domain.ConditionExpr;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.repository.CleaningRuleRepository;
import com.njuit.ti.governance.domain.repository.DqIssueRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * 清洗规则执行服务（tasks 3.2.6；SCN-02、REQ-07、AC-10、spec B.3/B.4）。
 *
 * <p><b>只改目标字段。</b>行的改写委托 {@link CleaningRule#applyTo}（返回副本、只替换
 * {@code target_field}），本类不按字段名分支，也不做「顺手修正」——一列一列地改，是「前后对照
 * 可回退」的前提；改动范围一旦超出对照记录，回退就会把没被规则碰过的列一起改回去。
 *
 * <p><b>留痕字段在入口拒收。</b>{@link #TRACE_FIELDS} 里的列不是「建议不要改」，而是
 * **不可改**：spec B.3 对职位名称原文写「原样保留不做改写」（归一错误的唯一追溯依据），
 * 来源三要素则是 BI-01「无来源不入库」的落地依据，改写它们等于伪造来源。规则配错时服务直接 40001，
 * 而不是跑完之后让人从一片干净的数据里发现追溯链断了。
 *
 * <p><b>命中即落台账（P-46 裁决 A）。</b>`dq_issue.issue_type` 的 CHECK（CK-47）只有缺失/重复/异常
 * 三值，装不下「清洗」这第四类，而 db-design 把 REQ-07 的命中数定义为
 * `GROUP BY rule_id COUNT(*)`——即清洗命中必须落这张表。故按**修复前的值**派生类型
 * （{@link #issueTypeOf}）：空值与「未标注」记「缺失」，其余记「异常」。这是把 REQ-07 的表达力
 * 迁就 CK-47 的一次映射，**不是新业务口径**，故在类内集中一处、并在文档里登记为约定。
 *
 * <p><b>{@code task_id} 与 {@code record_id} 留空。</b>前者：清洗跑在存量数据上、不隶属任何导入
 * 批次，落一个批次号会让这批问题混进那个批次的质量评分（评分按 {@code task_id} 汇总）。后者：
 * 入参是「列名 → 文本」，未承诺携带主键，编一个行列约定会让「同一记录被清洗两次」变成两条
 * 指向不同 id 的假记录；可追溯性由 {@code before_value / after_value} 成对承担。
 *
 * <p><b>执行前的三道校验：</b>规则存在、已启用、是清洗类型。停用规则被跑起来是配置语义的失效
 * （`is_enabled` 唯一可能的含义就是「执行时是否生效」）；把检测类规则当清洗执行则会绕过
 * 「检测只报问题、清洗才改值」的分工（3.2.4 的 {@code AbnormalDetector} 明确 {@code after_value} 留空）。
 *
 * <p>对应 tasks 3.2.6。
 */
@Service
public final class CleaningRuleService {

    /**
     * 不可被清洗改写的留痕字段。
     *
     * <ul>
     *   <li>{@code rawName}：spec B.3「职位名称原文……原样保留不做改写」，归一错误只能靠它追溯；</li>
     *   <li>{@code titleNameRaw} / {@code enterpriseNameRaw}：同上，是进归一与企业匹配的原文；</li>
     *   <li>{@code sourceChannel} / {@code sourceUrl} / {@code externalNo} / {@code collectTime}：
     *       来源三要素（DC-01），BI-01「无来源不入库」与 AC-12 溯源都靠它们。</li>
     * </ul>
     */
    static final Set<String> TRACE_FIELDS = Set.of(
            "rawName", "titleNameRaw", "enterpriseNameRaw",
            "sourceChannel", "sourceUrl", "externalNo", "collectTime");

    private final CleaningRuleRepository rules;
    private final DqIssueRepository issues;

    public CleaningRuleService(CleaningRuleRepository rules, DqIssueRepository issues) {
        if (rules == null) {
            throw new IllegalArgumentException("清洗规则仓储不能为空");
        }
        if (issues == null) {
            throw new IllegalArgumentException("质量问题仓储不能为空（命中要落台账）");
        }
        this.rules = rules;
        this.issues = issues;
    }

    /**
     * 对一批存量数据执行一条清洗规则。
     *
     * @param ruleId 规则 id（从库里读，不由调用方回传整条规则——回传的 action 与库里不一致时，
     *               「改了哪里」就变成两次不同的操作）
     * @param rows   待清洗的数据行（列名 → 文本）；空列表返回 0 命中
     * @return 清洗后的行（与入参同序、同长度）与逐行前后对照
     * @throws BusinessException        40001 规则不存在/类型不符/目标字段是留痕字段/条件非法；
     *                                  40901 规则已停用
     * @throws IllegalArgumentException rows 为 {@code null}（编程错误）
     */
    public CleaningOutcome execute(long ruleId, List<Map<String, String>> rows) {
        if (ruleId <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "清洗规则 id 必须为正：" + ruleId);
        }
        if (rows == null) {
            throw new IllegalArgumentException("待清洗的数据行不能为空（无数据请给空列表）");
        }
        CleaningRule rule = rules.findById(ruleId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.PARAM_INVALID, "清洗规则不存在：" + ruleId));
        if (!rule.enabled()) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "规则已停用，不能执行：" + rule.ruleName());
        }
        if (rule.ruleType() != RuleType.CLEANING) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "规则「" + rule.ruleName() + "」的类型是「" + rule.ruleType().code()
                            + "」，只有清洗类规则可执行");
        }
        if (TRACE_FIELDS.contains(rule.targetField())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "目标字段「" + rule.targetField() + "」是留痕字段，不可清洗（spec B.3、DC-01）");
        }

        ConditionExpr condition = ConditionExpr.parse(rule.conditionExpr());
        requireFieldPresent(condition, rows);

        List<Map<String, String>> cleanedRows = new ArrayList<>(rows.size());
        List<CleaningHit> hits = new ArrayList<>();
        for (int index = 0; index < rows.size(); index++) {
            Map<String, String> row = rows.get(index);
            if (row == null) {
                throw new IllegalArgumentException("第 " + (index + 1) + " 行数据为 null");
            }
            if (condition.matches(row)) {
                cleanedRows.add(rule.applyTo(row));
                hits.add(new CleaningHit(index, rule.diffFor(row.get(rule.targetField()))));
            } else {
                cleanedRows.add(new LinkedHashMap<>(row));
            }
        }
        CleaningOutcome outcome = new CleaningOutcome(ruleId, cleanedRows, hits);
        writeLedger(rule, outcome);
        return outcome;
    }

    /**
     * 把本次命中写进 {@code dq_issue}：一命中一行，`before_value / after_value` 成对。
     *
     * <p>写的是**全部命中**而不只是「值真变了」的行：AC-10 的命中数是 `COUNT(*) by rule_id`，
     * 「标记」这类动作命中但不改值，仍是规则命中（{@link CleaningOutcome#changedCount()} 单独回答
     * 「真改了几行」）。
     */
    private void writeLedger(CleaningRule rule, CleaningOutcome outcome) {
        if (outcome.hits().isEmpty()) {
            return;
        }
        List<DqIssue> rows = new ArrayList<>(outcome.hits().size());
        for (CleaningHit hit : outcome.hits()) {
            CleaningDiff diff = hit.diff();
            rows.add(new DqIssue(null, null, rule.id(), issueTypeOf(diff.before()),
                    rule.targetTable(), null, diff.field(),
                    "清洗规则「" + rule.ruleName() + "」命中（" + diff.field() + "）",
                    diff.before(), diff.after()));
        }
        issues.saveAll(rows);
    }

    /**
     * 按修复前的值派生问题类型（CK-47 只有缺失/重复/异常三值，没有「清洗」）。
     *
     * <p>空值与「未标注」→ 缺失（DC-07 的两种缺失表达），其余 → 异常。这不是新口径，是把
     * 「这条数据本来缺什么」映射到既有的三分类上；「重复」不可能由清洗产生（判重看来源键，与字段值无关）。
     */
    private static QualityIssueType issueTypeOf(String before) {
        if (before == null || before.isBlank() || EducationLevel.UNMARKED.code().equals(before)) {
            return QualityIssueType.MISSING;
        }
        return QualityIssueType.ABNORMAL;
    }

    /**
     * 条件字段必须出现在数据列中。
     *
     * <p>不做这一步的后果很隐蔽：`condition_expr` 里把 `workCity` 写成 `workCtiy`，求值时取不到列，
     * 按 {@code IS NULL} 判定就成了「所有行都命中」或「一行都不命中」，而两者都不会报错。
     * 数据行来自同一张表，列集合一致，看一眼首行即可确定列名集合。
     */
    private static void requireFieldPresent(ConditionExpr condition, List<Map<String, String>> rows) {
        if (rows.isEmpty() || rows.get(0) == null) {
            return;
        }
        if (!rows.get(0).containsKey(condition.field())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "条件字段「" + condition.field() + "」不在数据列中：" + rows.get(0).keySet());
        }
    }

    /** 一行命中的前后对照。`rowIndex` 是该行在入参列表中的下标（回退时对齐用）。 */
    public record CleaningHit(int rowIndex, CleaningDiff diff) {

        public CleaningHit {
            if (diff == null) {
                throw new IllegalArgumentException("前后对照不能为空");
            }
        }
    }

    /**
     * 一次清洗执行的结果。
     *
     * @param rows 清洗后的行，与入参同序同长度（未命中的行是原样副本）
     * @param hits 命中行的对照，按行号升序
     */
    public record CleaningOutcome(long ruleId, List<Map<String, String>> rows, List<CleaningHit> hits) {

        public CleaningOutcome {
            rows = List.copyOf(rows);
            hits = List.copyOf(hits);
        }

        /** 命中数：规则选中了多少行（含「标记」这类不改值的动作）。 */
        public int hitCount() {
            return hits.size();
        }

        /** 变化数：真正改写了值的行数。标记类命中不计入，避免把「标注过」当成「修好了」。 */
        public int changedCount() {
            return (int) hits.stream().filter(hit -> hit.diff().changed()).count();
        }

        public List<CleaningDiff> diffs() {
            return hits.stream().map(CleaningHit::diff).toList();
        }

        /**
         * 整批回退：按行号把每个命中字段写回清洗前的值。
         *
         * @return 与 {@link #rows()} 同序的原始数据
         */
        public List<Map<String, String>> revertAll() {
            Map<Integer, CleaningDiff> byIndex = hits.stream()
                    .collect(Collectors.toMap(CleaningHit::rowIndex, CleaningHit::diff));
            List<Map<String, String>> reverted = new ArrayList<>(rows.size());
            for (int index = 0; index < rows.size(); index++) {
                CleaningDiff diff = byIndex.get(index);
                reverted.add(diff == null ? rows.get(index) : diff.revert(rows.get(index)));
            }
            return List.copyOf(reverted);
        }
    }
}
