package com.njuit.ti.governance.domain;

import com.njuit.ti.common.enums.IssueStatus;
import com.njuit.ti.common.enums.QualityIssueType;

import java.time.LocalDateTime;

/**
 * 质量问题台账（`db-design` §6.2.5 {@code dq_issue}；REQ-06/07/08/09、BI-01、AC-07/08/09）。
 *
 * <p><b>只增不删、事实列不可改。</b>问题一旦被发现就是既成事实：删掉一条问题行，等于把「系统曾经
 * 脏过」这件事从记录里抹掉，下一轮质检还会再发现同一处，永远修不完也永远说不清。故：
 * <ul>
 *   <li>类上无 {@code delete}/{@code remove}，无 public setter；</li>
 *   <li>问题事实列（{@code issueType / targetTable / recordId / fieldName / description /
 *       beforeValue / afterValue}）构造后恒定；</li>
 *   <li>可写列只有 {@code status / handlerId / handledAt / handleResult} 四列，
 *       且只能经 {@link #startProcessing} / {@link #handle}；</li>
 *   <li>多次处理的历史（改派、二次结论）进 {@code sys_op_log}——本表不堆版本，
 *       否则「这条问题现在什么状态」要看最后一行才知道。</li>
 * </ul>
 *
 * <p>{@code rule_id} 为 null 表示人工发现，与「规则命中但取值为空」严格区分（DB-CUT-16 的注释就是
 * 这条要求的来源）：前者根本没跑规则，后者跑了但没测出东西，混为一谈会让规则命中数虚高。
 *
 * <p>{@code detected_at} 由 DB 默认值 {@code CURRENT_TIMESTAMP(3)} 填充，领域层不重复记时
 * （两处各记一次，回填与补录就会不一致）。
 *
 * <p>对应 tasks 2.3.6。
 */
public final class DqIssue {

    private final Long id;
    private final Long taskId;
    private final Long ruleId;
    private final QualityIssueType issueType;
    private final String targetTable;
    private final Long recordId;
    private final String fieldName;
    private final String description;
    private final String beforeValue;
    private final String afterValue;

    private IssueStatus status;
    private Long handlerId;
    private LocalDateTime handledAt;
    private String handleResult;

    /**
     * @param taskId    来源导入批次；人工巡检发现时为 null（{@code FK-35} 可空）
     * @param ruleId    规则来源；null = 人工发现
     * @param recordId  问题记录；重复问题指向「保留帖」时为 null
     */
    public DqIssue(Long id, Long taskId, Long ruleId, QualityIssueType issueType,
                   String targetTable, Long recordId, String fieldName,
                   String description, String beforeValue, String afterValue) {
        this.id = id;
        this.taskId = taskId;
        this.ruleId = ruleId;
        this.issueType = requireArg(issueType, "问题类型不能为空（CK-47）");
        this.targetTable = requireText(targetTable, "问题对象表不能为空");
        this.recordId = recordId;
        this.fieldName = trimToNull(fieldName);
        this.description = requireText(description, "问题描述不能为空");
        this.beforeValue = beforeValue;
        this.afterValue = afterValue;
        this.status = IssueStatus.PENDING;
    }

    /** 认领：只写处理人，不写结论（结论未定就先写，等于逼着人编一个）。 */
    public void startProcessing(long handlerId) {
        requireNotSettled();
        this.handlerId = handlerId;
        this.status = IssueStatus.PROCESSING;
    }

    /**
     * 结案：写处理人、处理时间与结论。
     *
     * @param outcome 只能取 {@link IssueStatus#HANDLED} 或 {@link IssueStatus#IGNORED}；
     *                忽略也要写结论——「为什么可以不处理」是下一个人最想知道的事
     * @throws IllegalArgumentException 结论为空、或目标状态不是两种结案态
     * @throws IllegalStateException    已结案（覆盖结论会让历史只剩最后一次，中间过程不可追）
     */
    public void handle(long handlerId, IssueStatus outcome, String handleResult) {
        requireArg(outcome, "处理结果状态不能为空");
        if (!outcome.isSettled()) {
            throw new IllegalArgumentException("结案状态只能是「已处理」或「已忽略」，实际 " + outcome.code());
        }
        requireNotSettled();
        this.handleResult = requireText(handleResult, "处理结果必填（结案必须留下结论）");
        this.handlerId = handlerId;
        this.handledAt = LocalDateTime.now();
        this.status = outcome;
    }

    private void requireNotSettled() {
        if (status.isSettled()) {
            throw new IllegalStateException("已结案的质量问题不得再次处理：" + status.code());
        }
    }

    public Long id() {
        return id;
    }

    public Long taskId() {
        return taskId;
    }

    public Long ruleId() {
        return ruleId;
    }

    public QualityIssueType issueType() {
        return issueType;
    }

    public String targetTable() {
        return targetTable;
    }

    public Long recordId() {
        return recordId;
    }

    public String fieldName() {
        return fieldName;
    }

    public String description() {
        return description;
    }

    public String beforeValue() {
        return beforeValue;
    }

    public String afterValue() {
        return afterValue;
    }

    public IssueStatus status() {
        return status;
    }

    public Long handlerId() {
        return handlerId;
    }

    public LocalDateTime handledAt() {
        return handledAt;
    }

    public String handleResult() {
        return handleResult;
    }

    /** 必填引用缺失按「业务数据不合法」处理（IAE），不抛 NPE：{@code null} 来自调用方漏填，
     *  不是空指针解引用事故，前端应拿到 400 而不是 500。 */
    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    private static String requireText(String value, String message) {
        String text = trimToNull(value);
        if (text == null) {
            throw new IllegalArgumentException(message);
        }
        return text;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
