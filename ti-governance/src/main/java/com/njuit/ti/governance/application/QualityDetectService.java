package com.njuit.ti.governance.application;

import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.common.enums.RuleType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.PostRecord;
import com.njuit.ti.governance.domain.detect.AbnormalDetector;
import com.njuit.ti.governance.domain.detect.DuplicateDetector;
import com.njuit.ti.governance.domain.detect.MissingDetector;
import com.njuit.ti.governance.domain.repository.CleaningRuleRepository;
import com.njuit.ti.governance.domain.repository.DqIssueRepository;
import com.njuit.ti.governance.domain.repository.JobPostQuery;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 数据质量检测服务（tasks 3.2.4；SCN-02、REQ-06、AC-07/08/09）。
 *
 * <p><b>本类只做编排。</b>三类判定分别在 {@link MissingDetector}、{@link DuplicateDetector}、
 * {@link AbnormalDetector} 里实现一次；这里负责三件事：取帖子、按顺序跑三个检测器、把结果落台账。
 * 把判定写回本类会让它变成「什么都管一点」的类，而三者的验收条件互不相关，改一个必然要重读整类。
 *
 * <p><b>三类口径全部来自 {@code dq_rule}</b>（P-47 裁决 A）：缺失与重复的基线规则由
 * `R__seed.sql` §3 播出，异常规则由业务配置。**规则缺席即不检测**——代码不内置兜底口径，
 * 否则「规则被删/被停用」会静默退化成「代码里还有一套」，配置就成了摆设。
 *
 * <p><b>批次成员由调用方给出（{@code postIds}），不按任务号查。</b>{@code job_post} 没有
 * {@code task_id} 列，批次归属在 `imp_row_result` 上，而那张表只授给 {@code ti_collection}
 * （`V2` B-1 段）。治理侧若为此要权限或走跨服务调用，都是用架构换方便。故由接口层把本批
 * 成功入库的 post id 传进来——这也正好让「部分行被拒收」的批次只检通过的帖子。
 *
 * <p><b>检测即落库。</b>3.2.8 的评分与 3.2.10 的台账都从 {@code dq_issue} 取数；不落库，
 * 「质量评分」与「台账」就没有数据源，而重跑检测会让同一批问题翻倍——所以落库是必需项，
 * 不是顺手。
 *
 * <p>对应 tasks 3.2.4。
 */
@Service
public final class QualityDetectService {

    private final JobPostQuery posts;
    private final DqIssueRepository issues;
    private final CleaningRuleRepository rules;
    private final MissingDetector missingDetector;
    private final DuplicateDetector duplicateDetector;
    private final AbnormalDetector abnormalDetector;

    public QualityDetectService(JobPostQuery posts, DqIssueRepository issues,
                                CleaningRuleRepository rules) {
        if (posts == null) {
            throw new IllegalArgumentException("发布帖查询端口不能为空");
        }
        if (issues == null) {
            throw new IllegalArgumentException("质量问题仓储不能为空");
        }
        if (rules == null) {
            throw new IllegalArgumentException("清洗规则仓储不能为空");
        }
        this.posts = posts;
        this.issues = issues;
        this.rules = rules;
        this.missingDetector = new MissingDetector();
        this.duplicateDetector = new DuplicateDetector();
        this.abnormalDetector = new AbnormalDetector();
    }

    /**
     * 对一批导入的帖子跑三类检测并落台账。
     *
     * @param taskId  来源导入批次，必须为正
     * @param postIds 本批成功入库的帖子 id；允许为空（整批拒收的批次）与重复（AC-08「同帖多采」）
     * @return 本次检测报告；`inspectedRecords` 是**去重后的记录数**，不是入参长度
     * @throws BusinessException        40001 当 taskId 非正
     * @throws IllegalArgumentException postIds 为 {@code null}（编程错误）
     */
    public DetectionReport detect(long taskId, List<Long> postIds) {
        if (taskId <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "导入任务 id 必须为正：" + taskId);
        }
        if (postIds == null) {
            throw new IllegalArgumentException("帖子 id 集合不能为空（无帖子请给空列表）");
        }

        List<PostRecord> batch = posts.findByIds(postIds);
        List<DqIssue> detected = new ArrayList<>();
        detected.addAll(missingDetector.detect(taskId, batch, rules.findEnabled(RuleType.MISSING)));
        detected.addAll(duplicateDetector.detect(taskId, batch, rules.findEnabled(RuleType.DUPLICATE)));
        detected.addAll(abnormalDetector.detect(taskId, batch, rules.findEnabled(RuleType.ABNORMAL)));

        if (!detected.isEmpty()) {
            issues.saveAll(detected);
        }
        return new DetectionReport(taskId, batch.size(), detected);
    }

    /**
     * 一次检测的结果。
     *
     * <p>{@code inspectedRecords} 与 {@code issues} 分开给出，是因为评分分母要的是「检了多少条记录」，
     * 而三要素分子要的是「多少条记录有问题」；用 {@code issues.size()} 冒充分母会把
     * 「一条记录缺 3 个字段」算成 3 条记录，合格率被系统性低估。
     *
     * @param inspectedRecords 本批**去重后**的记录数（AC-08：同帖 5 采 = 1 条）
     */
    public record DetectionReport(long taskId, int inspectedRecords, List<DqIssue> issues) {

        public DetectionReport {
            issues = List.copyOf(issues);
        }

        public List<DqIssue> issuesOf(QualityIssueType type) {
            return issues.stream().filter(issue -> issue.issueType() == type).toList();
        }

        public int missingCount() {
            return issuesOf(QualityIssueType.MISSING).size();
        }

        public int duplicateCount() {
            return issuesOf(QualityIssueType.DUPLICATE).size();
        }

        public int abnormalCount() {
            return issuesOf(QualityIssueType.ABNORMAL).size();
        }
    }
}
