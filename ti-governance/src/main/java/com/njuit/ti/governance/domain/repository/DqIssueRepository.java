package com.njuit.ti.governance.domain.repository;

import com.njuit.ti.common.enums.IssueStatus;
import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.QualityScorer;

import java.util.List;
import java.util.Optional;

/**
 * 数据质量台账仓储端口（`dq_issue`；REQ-06/08/09）。
 *
 * <p>四个方法分别服务：3.2.4 检测产出问题、3.2.10 逐条回溯、3.2.10 台账列表、
 * 3.2.8 评分取数。
 *
 * <p>**没有 `delete` / `update`**：台账只增，处理结论走聚合自身的 `handle()`
 * 再整行回写（`saveAll`），端口不提供「改一条」的入口——那等于允许绕过
 * 「已结案不得二次结案」这条领域规则。
 *
 * <p>`countQuality` 返回 {@link QualityScorer.QualityCounts} 而不是四个 `long`：
 * 四个数的语义（分母是「参与质检的记录数」、三个分子是「存在该类问题的**不同记录**数」）
 * 是 2.4.16 已定的口径，散成四个 `long` 让调用方自己组装，就给了「顺手把问题条数
 * 当记录数」的机会，而那种错只会让得分偏低、从结果上看不出来。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface DqIssueRepository {

    /**
     * 整批落检测产出的问题行。
     *
     * <p>调用方：tasks 3.2.4 `QualityDetectService`。
     */
    void saveAll(List<DqIssue> issues);

    /**
     * 按 id 取一条，作为回溯链的起点（渠道 → 采集时间 → 原始出处）。
     *
     * <p>调用方：tasks 3.2.10 `DqTraceService`。
     */
    Optional<DqIssue> findById(long issueId);

    /**
     * 按条件取一页台账。
     *
     * <p>调用方：tasks 3.2.10 `DqTraceService.openIssues`（台账默认视图）、
     * tasks 4.3.3 `DqIssueService.page`（`status` / `issueType` 筛选 + 分页）。
     *
     * <p><b>`status` 为 {@code null} 表示「未结案」</b>（待处理 + 处理中），不是「全部状态」：
     * 台账页打开时看的是待办，已结案的要显式筛才出来。这条口径由 3.2.10 定，
     * 放在此处明写，免得适配器把它实现成 `status IS NULL` 的恒假条件。
     *
     * @param status    目标状态；{@code null} = 未结案两类
     * @param issueType 问题类型；{@code null} = 不筛
     * @param offset    跳过行数，{@code >= 0}
     * @param limit     本页最多行数，必须为正
     */
    PageSlice<DqIssue> findPage(IssueStatus status, QualityIssueType issueType, int offset, int limit);

    /**
     * 某条记录上的全部问题（`WHERE record_id = ?`），按检出顺序。
     *
     * <p>调用方：tasks 4.3.3 `DqTraceService.tracePost`（溯源链的 `fixes` 段：这条帖子被谁、
     * 在哪个字段上、从什么改成了什么）。
     *
     * <p>`record_id` 为 NULL 的问题（重复问题指向「保留帖」）不属于任何一条具体记录，
     * 按 id 查不到它们是正确结果，不是遗漏。
     */
    List<DqIssue> findByRecordId(long recordId);

    /**
     * 按导入任务统计三要素评分所需的四个数（记录粒度、去重记录数）。
     *
     * <p>调用方：tasks 3.2.8 `QualityScoreService`（口径只在 2.4.16 实现，本方法只取数）。
     */
    QualityScorer.QualityCounts countQuality(long taskId);

    /**
     * 某一类问题涉及的**不同记录** id（`SELECT DISTINCT record_id ... WHERE task_id=? AND issue_type=?`）。
     *
     * <p>调用方：tasks 3.2.8 `QualityScoreService`（AC-11 的「可下钻到具体记录」）。
     *
     * <p>返回去重后的记录 id，与 {@link #countQuality(long)} 的三个分子**同源同口径**：
     * 下钻条数必须等于分子，否则「得分说 4 条有问题、列表却有 6 行」——同一记录缺 3 个字段
     * 会出 3 条 issue，按 issue 条数下钻就会重复列出同一条记录。
     *
     * <p>`record_id` 为 NULL 的问题（重复问题指向「保留帖」时允许为空）不进结果：
     * 没有记录 id 就下钻不到任何一条具体记录。
     */
    List<Long> findAffectedRecordIds(long taskId, QualityIssueType type);

    /**
     * 某条规则命中了多少行（`SELECT COUNT(*) FROM dq_issue WHERE rule_id = ?`；AC-10「命中数可查」）。
     *
     * <p>调用方：tasks 3.2.6 `CleaningRuleService` 的结果回显，以及 3.2.x 的规则命中统计。
     *
     * <p><b>为什么必须按 {@code rule_id} 计而不是按任务计。</b>db-design 把 REQ-07 的命中数定义为
     * `GROUP BY rule_id COUNT(*)`：清洗与检测的命中都不隶属于某个导入批次（清洗跑在存量数据上，
     * {@code task_id} 为空），按任务统计会让清洗命中数恒为 0。
     *
     * <p>{@code rule_id} 为 NULL 的行（人工发现）**不计入任何规则**——它们不是规则跑出来的。
     */
    long countByRule(long ruleId);
}
