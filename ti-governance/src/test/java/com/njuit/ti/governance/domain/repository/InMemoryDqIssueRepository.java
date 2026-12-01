package com.njuit.ti.governance.domain.repository;

import com.njuit.ti.common.enums.IssueStatus;
import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.QualityScorer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * {@link DqIssueRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>`countQuality` 的分母（参与质检的记录数）**由用例显式给定**：替身没有 `job_post`，
 * 无法自行知道这一批导入了多少行。与其在这里编一个「不同的 recordId 个数」冒充分母
 * （那会把「一条记录都没问题」算成 0/0，直接变成不可计算），不如把分母变成构造参数，
 * 让用例自己声明「这批检了 1000 行」。
 *
 * <p>三个分子按 **去重记录数** 统计（同一记录缺 3 个字段只算 1 条），与 2.4.16 已定的
 * 口径一致——若按问题条数计，得分会被字段多的记录系统性拉低，而结果看上去只是「低了一点」。
 */
public final class InMemoryDqIssueRepository implements DqIssueRepository {

    private final Map<Long, DqIssue> rows = new LinkedHashMap<>();
    private final int inspectedRecords;
    private long sequence = 0;

    public InMemoryDqIssueRepository(int inspectedRecords) {
        if (inspectedRecords < 0) {
            throw new IllegalArgumentException("参与质检的记录数不能为负：" + inspectedRecords);
        }
        this.inspectedRecords = inspectedRecords;
    }

    @Override
    public void saveAll(List<DqIssue> issues) {
        if (issues == null) {
            throw new IllegalArgumentException("问题批次不能为空");
        }
        for (DqIssue issue : issues) {
            if (issue.id() == null) {
                DqIssue saved = new DqIssue(++sequence, issue.taskId(), issue.ruleId(), issue.issueType(),
                        issue.targetTable(), issue.recordId(), issue.fieldName(), issue.description(),
                        issue.beforeValue(), issue.afterValue());
                rows.put(saved.id(), saved);
            } else {
                rows.put(issue.id(), issue);
            }
        }
    }

    @Override
    public Optional<DqIssue> findById(long issueId) {
        return Optional.ofNullable(rows.get(issueId));
    }

    @Override
    public PageSlice<DqIssue> findPage(IssueStatus status, QualityIssueType issueType,
                                       int offset, int limit) {
        if (offset < 0) {
            throw new IllegalArgumentException("跳过行数不能为负：" + offset);
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("台账取数条数必须为正：" + limit);
        }
        List<DqIssue> matched = new ArrayList<>();
        for (DqIssue issue : rows.values()) {
            if (!matchesStatus(issue, status) || (issueType != null && issue.issueType() != issueType)) {
                continue;
            }
            matched.add(issue);
        }
        int from = Math.min(offset, matched.size());
        int to = Math.min(from + limit, matched.size());
        return new PageSlice<>(matched.subList(from, to), matched.size());
    }

    @Override
    public List<DqIssue> findByRecordId(long recordId) {
        List<DqIssue> matched = new ArrayList<>();
        for (DqIssue issue : rows.values()) {
            if (issue.recordId() != null && issue.recordId() == recordId) {
                matched.add(issue);
            }
        }
        return List.copyOf(matched);
    }

    /** 与端口注释同口径：`status` 为空表示未结案两类，不是「全部状态」。 */
    private static boolean matchesStatus(DqIssue issue, IssueStatus status) {
        if (status != null) {
            return issue.status() == status;
        }
        return issue.status() == IssueStatus.PENDING || issue.status() == IssueStatus.PROCESSING;
    }

    @Override
    public QualityScorer.QualityCounts countQuality(long taskId) {
        return new QualityScorer.QualityCounts(inspectedRecords,
                distinctRecords(taskId, QualityIssueType.MISSING),
                distinctRecords(taskId, QualityIssueType.DUPLICATE),
                distinctRecords(taskId, QualityIssueType.ABNORMAL));
    }

    @Override
    public List<Long> findAffectedRecordIds(long taskId, QualityIssueType type) {
        if (type == null) {
            throw new IllegalArgumentException("问题类型不能为空");
        }
        Set<Long> recordIds = new LinkedHashSet<>();
        for (DqIssue issue : rows.values()) {
            if (issue.taskId() != null && issue.taskId() == taskId && issue.issueType() == type
                    && issue.recordId() != null) {
                recordIds.add(issue.recordId());
            }
        }
        return List.copyOf(recordIds);
    }

    @Override
    public long countByRule(long ruleId) {
        long count = 0;
        for (DqIssue issue : rows.values()) {
            if (issue.ruleId() != null && issue.ruleId() == ruleId) {
                count++;
            }
        }
        return count;
    }

    /**
     * 未结案的问题（测试便捷方法，**不属于端口**）。
     *
     * <p>3.2.x 的既有用例逐条断言「台账里现在有几条待办」，写法是 `findOpen(10)`；端口改成
     * 带筛选与分页的 {@link #findPage} 之后，这层便利留在替身上即可——把它塞回端口会让
     * 生产适配器多实现一个「没有筛选的取数」，而那正是 P-60 ③ 要收掉的东西。
     */
    public List<DqIssue> findOpen(int limit) {
        return findPage(null, null, 0, limit).items();
    }

    /** 清空并复位编号：同一 Spring 上下文里多条用例共用这个替身。 */
    public void clear() {
        rows.clear();
        sequence = 0;
    }

    private int distinctRecords(long taskId, QualityIssueType type) {        Set<Long> recordIds = new LinkedHashSet<>();
        for (DqIssue issue : rows.values()) {
            // 与 findAffectedRecordIds 同口径：record_id 为空的问题（重复问题指向「保留帖」）
            // 落不到具体记录，既不算进分子，也不出现在下钻清单里
            if (issue.taskId() != null && issue.taskId() == taskId && issue.issueType() == type
                    && issue.recordId() != null) {
                recordIds.add(issue.recordId());
            }
        }
        return recordIds.size();
    }
}
