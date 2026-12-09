package com.njuit.ti.resource.domain;

import com.njuit.ti.common.enums.SuggestionState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.time.LocalDateTime;

/**
 * 课程更新建议（`db-design` §6.2.5 {@code course_update_suggestion}；REQ-25/26、AC-31/32、SCN-06）。
 *
 * <p>两条硬约束：
 * <ol>
 *   <li><b>依据不可为空</b>（{@code CK-55}）——REQ-25 原话「须附依据」。没有依据的建议无法评审，
 *       事后也无法解释课程为什么这么改；</li>
 *   <li><b>审批人不得是提交人</b>（{@code CK-57}）——**v3.12 起超管例外**：调用方可以通过
 *       {@code selfApprovalAllowed=true} 放行（人类裁决「admin 是超级管理员，可审批所有人的
 *       包括自己」），专业负责人仍不可。领域只接收这个标记、不解析角色，角色知识留在接口层。</li>
 * </ol>
 *
 * <p>状态按 {@link SuggestionState} 的三值转移表走：{@code 待审批 → 已通过/已驳回}，两个终态
 * 都不可改判（改结论只能新提一条）。驳回理由必填——SCN-06 明确要求保留，且没有理由的驳回
 * 会让提出人反复提交同一条建议。
 *
 * <p>对应 tasks 2.3.10。
 */
public final class CourseUpdateSuggestion {

    private final Long id;
    private final Long courseId;
    private final Long proposerId;
    private final String content;
    private final String basis;
    private final Long relatedSkillTagId;
    private final String relatedMetricCode;

    private SuggestionState status;
    private Long approverId;
    private LocalDateTime approvedAt;
    private String rejectReason;

    /**
     * @param relatedMetricCode MET 编号（如 {@code MET-02}），可空；跨模块只传编号，不引用
     *                          {@code ti-analysis} 的指标枚举——业务模块之间零引用是 ArchUnit 门禁
     */
    public CourseUpdateSuggestion(Long id, Long courseId, Long proposerId,
                                  String content, String basis,
                                  Long relatedSkillTagId, String relatedMetricCode) {
        this.id = id;
        this.courseId = requireArg(courseId, "所属课程不能为空（FK-43）");
        this.proposerId = requireArg(proposerId, "提交人不能为空（FK-44）");
        this.content = requireText(content, "建议内容不能为空（CK-54）");
        this.basis = requireText(basis, "建议依据不能为空：REQ-25 要求须附依据（CK-55）");
        this.relatedSkillTagId = relatedSkillTagId;
        this.relatedMetricCode = trimToNull(relatedMetricCode);
        this.status = SuggestionState.PENDING;
    }

    /**
     * 通过。
     *
     * @param selfApprovalAllowed 是否允许「审批人 = 提交人」。**由调用方按权限决定**
     *                            （v3.12：超管可自批，专业负责人不可）；领域只表达
     *                            「本次操作是否被允许自批」，不引入角色知识
     * @throws BusinessException {@code 40301} 审批人 = 提交人且未获自批许可；{@code 40901} 已结案
     */
    public void approve(long approverId, boolean selfApprovalAllowed) {
        decide(approverId, SuggestionState.APPROVED, selfApprovalAllowed);
        this.rejectReason = null;
    }

    /**
     * 驳回。
     *
     * @param reason 驳回理由，必填（{@code CK-58}、SCN-06）
     * @param selfApprovalAllowed 语义同 {@link #approve}
     * @throws BusinessException {@code 40301} 审批人 = 提交人且未获自批许可；{@code 40901} 已结案
     */
    public void reject(long approverId, String reason, boolean selfApprovalAllowed) {
        String text = requireText(reason, "驳回必须说明理由（CK-58）");
        decide(approverId, SuggestionState.REJECTED, selfApprovalAllowed);
        this.rejectReason = text;
    }

    private void decide(long approverId, SuggestionState target, boolean selfApprovalAllowed) {
        if (!selfApprovalAllowed && approverId == proposerId) {
            throw new BusinessException(ErrorCode.NO_PERMISSION,
                    "不得审批自己提交的建议（CK-57）：proposer=%s", proposerId);
        }
        this.status = status.transitTo(target);
        this.approverId = approverId;
        this.approvedAt = LocalDateTime.now();
    }

    public Long id() {
        return id;
    }

    public Long courseId() {
        return courseId;
    }

    public Long proposerId() {
        return proposerId;
    }

    public String content() {
        return content;
    }

    public String basis() {
        return basis;
    }

    public Long relatedSkillTagId() {
        return relatedSkillTagId;
    }

    public String relatedMetricCode() {
        return relatedMetricCode;
    }

    public SuggestionState status() {
        return status;
    }

    public Long approverId() {
        return approverId;
    }

    public LocalDateTime approvedAt() {
        return approvedAt;
    }

    public String rejectReason() {
        return rejectReason;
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
