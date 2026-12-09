package com.njuit.ti.resource.domain;

import com.njuit.ti.common.enums.SuggestionState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.3.9：建议内容与依据均不可为空（REQ-25）；审批人不得等于提交人（`CK-57`）；
 * 状态只能按 {@code 待审批 → 已通过/已驳回} 流转。
 *
 * <p>「须附依据」是 REQ-25 的硬要求，不是格式洁癖：教师提的每条建议都会影响课程调整，
 * 没有依据的建议无法评审、也无法在年度复盘时说明为什么这么改（AC-31/AC-32 要留痕）。
 *
 * <p>自批拦截放在领域内、与库层 `CK-57` 双保险：库层保证「存不进去」，领域层保证「错在提交前」——
 * 等到 INSERT 撞约束才报错，前端只能显示一条 500。
 */
@DisplayName("2.3.9 课程更新建议（CK-54/55/56/57/58 · REQ-25/26）")
class CourseUpdateSuggestionTest {

    @Test
    @DisplayName("建议内容与依据均不可为空（REQ-25）")
    void contentAndBasisAreMandatory() {
        assertThatThrownBy(() -> suggestion(" ", "近三年岗位数增长 42%"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> suggestion("建议增加云原生课程", "  "))
                .isInstanceOf(IllegalArgumentException.class);
        // 关联标签与指标可空（建议可以只讲现象、不挂指标）
        assertThat(suggestion("建议增加云原生课程", "近三年岗位数增长 42%").status())
                .isEqualTo(SuggestionState.PENDING);
    }

    @Test
    @DisplayName("审批人不得等于提交人，通过与驳回都拦（CK-57）")
    void selfApprovalRejected() {
        CourseUpdateSuggestion selfApprove = suggestion("建议增加云原生课程", "依据");
        assertThatThrownBy(() -> selfApprove.approve(88L, false))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NO_PERMISSION);
        assertThat(selfApprove.status()).isEqualTo(SuggestionState.PENDING);

        CourseUpdateSuggestion selfReject = suggestion("建议增加云原生课程", "依据");
        assertThatThrownBy(() -> selfReject.reject(88L, "不同意", false))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NO_PERMISSION);
    }

    @Test
    @DisplayName("超管可审批自己提交的建议（v3.12：自批许可由调用方给出）")
    void selfApprovalAllowedWhenPermitted() {
        CourseUpdateSuggestion approved = suggestion("建议增加云原生课程", "依据");
        approved.approve(88L, true);
        assertThat(approved.status()).isEqualTo(SuggestionState.APPROVED);
        assertThat(approved.approverId()).isEqualTo(88L);

        CourseUpdateSuggestion rejected = suggestion("建议增加云原生课程", "依据");
        rejected.reject(88L, "自己撤回", true);
        assertThat(rejected.status()).isEqualTo(SuggestionState.REJECTED);
        assertThat(rejected.approverId()).isEqualTo(88L);
    }

    @Test
    @DisplayName("状态只能前进：已通过不可改判、待审批不可跳过审批人")
    void stateOnlyMovesForward() {
        CourseUpdateSuggestion approved = suggestion("建议增加云原生课程", "依据");
        approved.approve(9L, false);

        assertThatThrownBy(() -> approved.reject(9L, "改主意了", false))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.STATE_CONFLICT);
        assertThat(approved.status()).isEqualTo(SuggestionState.APPROVED);
    }

    @Test
    @DisplayName("通过写审批人与时间、不写驳回理由；驳回必须给理由（CK-58）")
    void approvalTrail() {
        CourseUpdateSuggestion approved = suggestion("建议增加云原生课程", "依据");
        approved.approve(9L, false);
        assertThat(approved.approverId()).isEqualTo(9L);
        assertThat(approved.approvedAt()).isNotNull();
        assertThat(approved.rejectReason()).isNull();

        CourseUpdateSuggestion rejected = suggestion("建议增加云原生课程", "依据");
        assertThatThrownBy(() -> rejected.reject(9L, "  ", false))
                .isInstanceOf(IllegalArgumentException.class);
        rejected.reject(9L, "与现有课程重复", false);
        assertThat(rejected.status()).isEqualTo(SuggestionState.REJECTED);
        assertThat(rejected.rejectReason()).isEqualTo("与现有课程重复");
    }

    @Test
    @DisplayName("同一建议不可重复审批")
    void doubleDecisionRejected() {
        CourseUpdateSuggestion suggestion = suggestion("建议增加云原生课程", "依据");
        suggestion.approve(9L, false);
        assertThatThrownBy(() -> suggestion.approve(10L, false))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.STATE_CONFLICT);
    }

    private static CourseUpdateSuggestion suggestion(String content, String basis) {
        return new CourseUpdateSuggestion(null, 100L, 88L, content, basis, null, "MET-02");
    }
}
