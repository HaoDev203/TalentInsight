package com.njuit.ti.system.application;

import com.njuit.ti.common.enums.ApprovalBizType;
import com.njuit.ti.common.enums.ReviewState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.domain.repository.InMemoryReviewTaskRepository;
import com.njuit.ti.system.domain.repository.ReviewTaskRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 3.9.5：通用复核服务（SCN-09、REQ-35、AC-42、BI-07）。
 *
 * <p>关键可验行为：① 关键操作未复核不生效（`isEffective` 对外暴露，供 5.2.6 的拦截切面复用）；
 * ② 复核后留两个操作人（applicant + approver）；③ 提交人不能自审（40301，与 2.3.18 聚合同码）。
 * 状态机本身由 ReviewTask 承载（2.3.18 已验），本类只做编排与生效判定。
 */
@DisplayName("3.9.5 通用复核服务（REQ-35 · AC-42）")
class ReviewServiceTest {

    private final ReviewTaskRepository repository = new InMemoryReviewTaskRepository();
    private final ReviewService service = new ReviewService(repository);

    @Test
    @DisplayName("未复核不生效，审批通过后才生效（AC-42）")
    void effectiveOnlyAfterReview() {
        long requestId = service.submit(ApprovalBizType.REPORT_EXPORT, "report-2026", "{}", 11L);

        assertThat(service.isEffective(requestId)).isFalse();
        service.approve(requestId, 22L);
        assertThat(service.isEffective(requestId)).isTrue();
    }

    @Test
    @DisplayName("复核后留两个操作人：申请人与审批人（AC-42）")
    void twoOperatorsRecorded() {
        long requestId = service.submit(ApprovalBizType.REPORT_EXPORT, "report-2026", "{}", 11L);

        ReviewService.ReviewOutcome outcome = service.approve(requestId, 22L);

        assertThat(outcome.applicantId()).isEqualTo(11L);
        assertThat(outcome.approverId()).isEqualTo(22L);
        assertThat(outcome.status()).isEqualTo(ReviewState.APPROVED);
        assertThat(outcome.approvedAt()).isNotNull();
    }

    @Test
    @DisplayName("驳回不生效，且留审批人（AC-42）")
    void rejectedNotEffective() {
        long requestId = service.submit(ApprovalBizType.REPORT_EXPORT, "report-2026", "{}", 11L);

        ReviewService.ReviewOutcome outcome = service.reject(requestId, 22L);

        assertThat(outcome.status()).isEqualTo(ReviewState.REJECTED);
        assertThat(outcome.approverId()).isEqualTo(22L);
        assertThat(service.isEffective(requestId)).isFalse();
    }

    @Test
    @DisplayName("提交人不能自审 40301（BI-07，越权不是状态冲突）")
    void selfReviewRejected() {
        long requestId = service.submit(ApprovalBizType.REPORT_EXPORT, "report-2026", "{}", 11L);

        assertThatThrownBy(() -> service.approve(requestId, 11L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NO_PERMISSION);
        assertThat(service.isEffective(requestId)).isFalse();
    }

    @Test
    @DisplayName("复核后不可改判 40901")
    void doubleReviewRejected() {
        long requestId = service.submit(ApprovalBizType.REPORT_EXPORT, "report-2026", "{}", 11L);
        service.approve(requestId, 22L);

        assertThatThrownBy(() -> service.reject(requestId, 33L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.STATE_CONFLICT);
    }

    @Test
    @DisplayName("复核任务不存在时 40401，不静默当成已通过")
    void unknownTaskRejected() {
        assertThatThrownBy(() -> service.approve(9999L, 22L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NOT_FOUND);
        assertThatThrownBy(() -> service.isEffective(9999L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NOT_FOUND);
    }
}
