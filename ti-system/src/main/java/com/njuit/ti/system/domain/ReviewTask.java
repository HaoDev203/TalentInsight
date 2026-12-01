package com.njuit.ti.system.domain;

import com.njuit.ti.common.enums.ApprovalBizType;
import com.njuit.ti.common.enums.ReviewState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.time.LocalDateTime;

/**
 * 复核/授权申请（`db-design` §6.2.7 {@code sys_approval}；REQ-35、plan 7.2、BI-07）。
 *
 * <p><b>双人复核</b>：系统管理员提交（{@code applicantId}）→ 安全管理员审批（{@code approverId}）。
 * 自审在领域层就拒（{@code 40301}），库层 {@code CK-76} 再兜一次：
 * 前端不给按钮只挡手滑，直接调接口才是真实威胁。
 *
 * <p><b>申请内容只读</b>：{@code payloadJson} 是提交时刻的快照（授权变更前后值）。
 * 待复核期间任何一方都不能改它——否则「批准的是 A，执行的是 B」，审批记录失去意义。
 * 本类只改 {@code status / approverId / approvedAt} 三列。
 *
 * <p>四态按 {@link ReviewState} 的转移表走：{@code 待复核 → 已通过/已驳回/已过期}。
 * {@code 已过期} 的期限长度未定义（plan 12.2 OI-20），故本类只提供 {@link #expire()} 入口、
 * 不内置天数——期限确认后由定时任务调用，表结构与枚举都不用改。
 *
 * <p>对应 tasks 2.3.18。
 */
public final class ReviewTask {

    private final Long id;
    private final ApprovalBizType bizType;
    private final String bizId;
    private final String payloadJson;
    private final Long applicantId;
    private final LocalDateTime appliedAt;

    private ReviewState status;
    private Long approverId;
    private LocalDateTime approvedAt;

    public ReviewTask(Long id, ApprovalBizType bizType, String bizId, String payloadJson,
                      Long applicantId, LocalDateTime appliedAt) {
        this.id = id;
        this.bizType = requireArg(bizType, "业务类型不能为空（CK-74）");
        this.bizId = trimToNull(bizId);
        this.payloadJson = requireText(payloadJson, "申请内容快照不能为空（CK-75）");
        this.applicantId = requireArg(applicantId, "申请人不能为空（FK-59）");
        this.appliedAt = requireArg(appliedAt, "申请时间不能为空");
        this.status = ReviewState.PENDING;
    }

    /** 通过：只有第二人能批，且只写审批三列。 */
    public void approve(long approverId) {
        decide(approverId, ReviewState.APPROVED);
    }

    /** 驳回：同样要求第二人；结论同样不可改判。 */
    public void reject(long approverId) {
        decide(approverId, ReviewState.REJECTED);
    }

    /**
     * 置为「已过期」。
     *
     * <p>不设默认期限（OI-20 未裁）：什么时候调用由调度决定，本类只管这条边合法。
     */
    public void expire() {
        this.status = status.transitTo(ReviewState.EXPIRED);
    }

    private void decide(long approverId, ReviewState target) {
        if (approverId == applicantId) {
            throw new BusinessException(ErrorCode.NO_PERMISSION,
                    "申请人不得复核自己的申请（CK-76）：applicant=%s", applicantId);
        }
        this.status = status.transitTo(target);
        this.approverId = approverId;
        this.approvedAt = LocalDateTime.now();
    }

    public Long id() {
        return id;
    }

    public ApprovalBizType bizType() {
        return bizType;
    }

    public String bizId() {
        return bizId;
    }

    public String payloadJson() {
        return payloadJson;
    }

    public Long applicantId() {
        return applicantId;
    }

    public LocalDateTime appliedAt() {
        return appliedAt;
    }

    public ReviewState status() {
        return status;
    }

    public Long approverId() {
        return approverId;
    }

    public LocalDateTime approvedAt() {
        return approvedAt;
    }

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
