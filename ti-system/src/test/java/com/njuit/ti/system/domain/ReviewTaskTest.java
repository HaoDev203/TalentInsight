package com.njuit.ti.system.domain;

import com.njuit.ti.common.enums.ApprovalBizType;
import com.njuit.ti.common.enums.ReviewState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.3.17：提交人不得为复核人；未复核前业务对象状态不得推进。
 *
 * <p>双人复核的关键不是「界面不给按钮」，而是<b>领域层拒绝自审</b>：一次直接调用
 * {@code approve(applicantId)} 就能绕过界面（{@code CK-76} 在库层再兜一次，
 * 但要等 INSERT 才知道，前端只能显示 500）。
 *
 * <p>「未复核前目标对象状态不得推进」在本层的落点是：申请内容（{@code payload_json}）
 * 待复核期间**只读**，本类只持有、不改写；真正推动业务对象的是审批通过之后的执行者，
 * 而审批动作本身只改本行的 {@code status/approverId/approvedAt}。
 */
@DisplayName("2.3.17 复核申请（sys_approval · CK-76/77 · REQ-35 · BI-07）")
class ReviewTaskTest {

    private static final String PAYLOAD = "{\"from\":\"TEACHER\",\"to\":\"DATA_ANALYST\"}";
    private static final LocalDateTime APPLIED = LocalDateTime.of(2026, 11, 30, 9, 0);

    @Test
    @DisplayName("提交人不得作为复核人（CK-76）")
    void selfReviewRejected() {
        ReviewTask task = task();
        assertThatThrownBy(() -> task.approve(1L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NO_PERMISSION);
        assertThat(task.status()).isEqualTo(ReviewState.PENDING);
        assertThat(task.approverId()).isNull();
    }

    @Test
    @DisplayName("待复核期间申请内容与业务对象不被改写")
    void payloadIsReadOnlyBeforeDecision() {
        ReviewTask task = task();
        assertThat(task.payloadJson()).isEqualTo(PAYLOAD);
        assertThat(task.status()).isEqualTo(ReviewState.PENDING);
        assertThat(task.approvedAt()).isNull();

        // 唯一改状态的入口是 approve/reject；两者都要求第二人
        task.approve(2L);
        assertThat(task.payloadJson()).isEqualTo(PAYLOAD);
        assertThat(task.status()).isEqualTo(ReviewState.APPROVED);
    }

    @Test
    @DisplayName("通过后同时记录申请人与复核人")
    void bothOperatorsRecorded() {
        ReviewTask task = task();
        task.approve(2L);

        assertThat(task.applicantId()).isEqualTo(1L);
        assertThat(task.approverId()).isEqualTo(2L);
        assertThat(task.approvedAt()).isNotNull();
    }

    @Test
    @DisplayName("已复核不可改判：改结论只能重新提交新申请")
    void decisionIsFinal() {
        ReviewTask approved = task();
        approved.approve(2L);
        assertThatThrownBy(() -> approved.reject(3L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.STATE_CONFLICT);
        assertThat(approved.status()).isEqualTo(ReviewState.APPROVED);
    }

    @Test
    @DisplayName("驳回同样禁止自审，且状态落「已驳回」")
    void rejectAlsoRequiresSecondPerson() {
        ReviewTask task = task();
        assertThatThrownBy(() -> task.reject(1L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NO_PERMISSION);

        task.reject(4L);
        assertThat(task.status()).isEqualTo(ReviewState.REJECTED);
        assertThat(task.approverId()).isEqualTo(4L);
    }

    @Test
    @DisplayName("申请内容与申请人必填，申请时刻必填")
    void requiredFields() {
        assertThatThrownBy(() -> new ReviewTask(null, ApprovalBizType.ROLE_GRANT, "1",
                " ", 1L, APPLIED)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReviewTask(null, ApprovalBizType.ROLE_GRANT, "1",
                PAYLOAD, null, APPLIED)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReviewTask(null, ApprovalBizType.ROLE_GRANT, "1",
                PAYLOAD, 1L, null)).isInstanceOf(IllegalArgumentException.class);
    }

    private static ReviewTask task() {
        return new ReviewTask(null, ApprovalBizType.ROLE_GRANT, "42", PAYLOAD, 1L, APPLIED);
    }
}
