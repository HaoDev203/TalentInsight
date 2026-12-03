package com.njuit.ti.governance.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.enums.IssueStatus;
import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.QualityScorer;
import com.njuit.ti.governance.domain.repository.DqIssueRepository;
import com.njuit.ti.governance.domain.repository.PageSlice;
import com.njuit.ti.governance.infra.mapper.DqIssueMapper;
import com.njuit.ti.governance.infra.po.DqIssuePO;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * {@link DqIssueRepository} 的 MySQL 实现（tasks 5.1.2）。
 *
 * <p><b>评分分母来自 {@code imp_row_result}</b>（{@code countInspectedRecords}），
 * 不是从 {@code dq_issue} 自数：后者会把分母算成「有问题的记录数」，三个比率恒为 1.0。
 * 该表的 SELECT 授权见 {@code V5__governance_read_grants.sql}。
 */
@Profile("!test")
@Repository
public class DqIssueRepositoryImpl implements DqIssueRepository {

    private final DqIssueMapper mapper;

    public DqIssueRepositoryImpl(DqIssueMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    @Transactional
    public void saveAll(List<DqIssue> issues) {
        for (DqIssue issue : issues) {
            DqIssuePO po = toPo(issue);
            if (issue.id() == null) {
                mapper.insert(po);
            } else {
                // 已存在的台账行只允许改处理态（见 DqIssue.handle 的约束），updateById 恰好只覆盖变化列
                mapper.updateById(po);
            }
        }
    }

    @Override
    public Optional<DqIssue> findById(long issueId) {
        return Optional.ofNullable(mapper.selectById(issueId)).map(DqIssueRepositoryImpl::toDomain);
    }

    @Override
    public PageSlice<DqIssue> findPage(IssueStatus status, QualityIssueType issueType, int offset, int limit) {
        var query = Wrappers.<DqIssuePO>query();
        if (status != null) {
            query.eq("status", status.code());
        }
        if (issueType != null) {
            query.eq("issue_type", issueType.code());
        }
        long total = mapper.selectCount(query);
        if (total == 0) {
            return PageSlice.empty();
        }
        List<DqIssue> items = mapper.selectList(query.orderByDesc("detected_at").orderByDesc("id")
                        .last("LIMIT " + Math.max(1, limit) + " OFFSET " + Math.max(0, offset)))
                .stream().map(DqIssueRepositoryImpl::toDomain).toList();
        return new PageSlice<>(items, total);
    }

    @Override
    public List<DqIssue> findByRecordId(long recordId) {
        return mapper.selectList(Wrappers.<DqIssuePO>query().eq("record_id", recordId).orderByAsc("id"))
                .stream().map(DqIssueRepositoryImpl::toDomain).toList();
    }

    @Override
    public QualityScorer.QualityCounts countQuality(long taskId) {
        return new QualityScorer.QualityCounts(
                (int) mapper.countInspectedRecords(taskId),
                (int) mapper.countDistinctRecords(taskId, QualityIssueType.MISSING.code()),
                (int) mapper.countDistinctRecords(taskId, QualityIssueType.DUPLICATE.code()),
                (int) mapper.countDistinctRecords(taskId, QualityIssueType.ABNORMAL.code()));
    }

    @Override
    public List<Long> findAffectedRecordIds(long taskId, QualityIssueType type) {
        if (type == null) {
            throw new IllegalArgumentException("问题类型不能为空");
        }
        // 与 countQuality 走同一条 DISTINCT 口径：两处若各写一份 SQL，迟早出现
        // 「列表 7 条、计数 8 条」这种无法自证的问题
        return mapper.selectList(Wrappers.<DqIssuePO>query()
                        .select("DISTINCT record_id")
                        .eq("task_id", taskId)
                        .eq("issue_type", type.code())
                        .isNotNull("record_id"))
                .stream().map(po -> po.recordId).toList();
    }

    @Override
    public long countByRule(long ruleId) {
        return mapper.countByRule(ruleId);
    }

    // --- 映射 ---

    private static DqIssue toDomain(DqIssuePO po) {
        QualityIssueType type = QualityIssueType.of(po.issueType)
                .orElseThrow(() -> new IllegalStateException("dq_issue.issue_type 取值非法：" + po.issueType));
        DqIssue issue = new DqIssue(po.id, po.taskId, po.ruleId, type, po.targetTable, po.recordId,
                po.fieldName, po.description, po.beforeValue, po.afterValue);
        IssueStatus status = IssueStatus.of(po.status)
                .orElseThrow(() -> new IllegalStateException("dq_issue.status 取值非法：" + po.status));
        if (status == IssueStatus.PROCESSING) {
            issue.startProcessing(po.handlerId);
        } else if (status.isSettled()) {
            // handle 会把处理时间刷成 now：库里那一列（handled_at）在写入时已经存过真实时间，
            // 读回的对象只用于展示与状态判定，时间以库为准（列表接口直接读 PO 的 handledAt）。
            issue.handle(po.handlerId, status, po.handleResult);
        }
        return issue;
    }

    private static DqIssuePO toPo(DqIssue issue) {
        DqIssuePO po = new DqIssuePO();
        po.id = issue.id();
        po.taskId = issue.taskId();
        po.ruleId = issue.ruleId();
        po.issueType = issue.issueType().code();
        po.targetTable = issue.targetTable();
        po.recordId = issue.recordId();
        po.fieldName = issue.fieldName();
        po.description = issue.description();
        po.beforeValue = issue.beforeValue();
        po.afterValue = issue.afterValue();
        po.status = issue.status().code();
        po.handlerId = issue.handlerId();
        po.handledAt = issue.handledAt();
        po.handleResult = issue.handleResult();
        return po;
    }
}
