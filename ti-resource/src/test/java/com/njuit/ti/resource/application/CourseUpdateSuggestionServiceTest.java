package com.njuit.ti.resource.application;

import com.njuit.ti.common.enums.SuggestionState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.domain.CourseUpdateSuggestion;
import com.njuit.ti.resource.domain.repository.CourseUpdateSuggestionRepository;
import com.njuit.ti.resource.domain.repository.InMemoryCourseUpdateSuggestionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 3.7.1：课程更新建议的应用编排（SCN-06、REQ-25/26、AC-31/AC-32）。
 *
 * <p>领域规则（依据必填、不自批、终态不可改判）已在 2.3.9/2.3.10 的
 * {@code CourseUpdateSuggestionTest} 中逐条验证；本类只验证**服务边界**上三件领域做不了的事：
 * ① 把领域构造器的 {@code IllegalArgumentException} 映射为 40001（全局兜底会把 IAE 报成 50000，
 * 而 4.5.5 明确要求缺依据 → 40001）；② 审批/驳回后把状态变更**写回仓储**（领域对象自己不会持久化）；
 * ③ 建议不存在时显式报 40401，不吞成「审批成功」。
 *
 * <p>错误码以 plan 6.2 :811 为准：自批 40301、非法状态转移 40901。tasks 3.7.1 原写「自批 40901」
 * 与 plan 及本文件 4.5.5/3.9.5 冲突，按单处笔误订正（P-51），不改已交付的领域代码。
 */
@DisplayName("3.7.1 课程更新建议服务（REQ-25/26 · AC-31/32）")
class CourseUpdateSuggestionServiceTest {

    private final CourseUpdateSuggestionRepository repository = new InMemoryCourseUpdateSuggestionRepository();
    private final CourseUpdateSuggestionService service = new CourseUpdateSuggestionService(repository);

    @Test
    @DisplayName("提交缺依据：40001 且错误信息点名「依据」，不落库")
    void rejectsSubmitWithoutBasis() {
        assertThatThrownBy(() -> submit("建议增加云原生课程", null))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.PARAM_INVALID)
                .hasMessageContaining("依据");

        // 课程 id、提交人、建议内容齐全，只有依据缺失——证明拒的是依据，不是别的必填项
        assertThatThrownBy(() -> submit("建议增加云原生课程", "  \t "))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.PARAM_INVALID)
                .hasMessageContaining("依据");
    }

    @Test
    @DisplayName("提交缺建议内容：40001 且点名「内容」")
    void rejectsSubmitWithoutContent() {
        assertThatThrownBy(() -> submit("   ", "近三年岗位数增长 42%"))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.PARAM_INVALID)
                .hasMessageContaining("内容");
    }

    @Test
    @DisplayName("正常提交：落库为待审批，id 回填，关联字段不丢")
    void submitPersistsAsPending() {
        CourseUpdateSuggestion saved = submit("建议增加云原生课程", "MET-02 显示近三年缺口 40 项");

        assertThat(saved.id()).isNotNull();
        assertThat(saved.status()).isEqualTo(SuggestionState.PENDING);
        assertThat(saved.courseId()).isEqualTo(100L);
        assertThat(saved.proposerId()).isEqualTo(88L);
        assertThat(saved.relatedMetricCode()).isEqualTo("MET-02");
        assertThat(repository.findById(saved.id())).contains(saved);
    }

    @Test
    @DisplayName("审批通过：写回仓储，审批人与时间非空（AC-32）")
    void approveRecordsApproverAndTime() {
        long id = submit("建议增加云原生课程", "MET-02 缺口").id();

        CourseUpdateSuggestion reviewed = service.approve(id, 9L, false);

        assertThat(reviewed.status()).isEqualTo(SuggestionState.APPROVED);
        assertThat(reviewed.approverId()).isEqualTo(9L);
        assertThat(reviewed.approvedAt()).isNotNull();
        assertThat(repository.findById(id)).get()
                .extracting(CourseUpdateSuggestion::status, CourseUpdateSuggestion::approverId)
                .containsExactly(SuggestionState.APPROVED, 9L);
    }

    @Test
    @DisplayName("驳回：理由必填且写回；空理由 40001 不改状态")
    void rejectRequiresReasonAndPersists() {
        long id = submit("建议增加云原生课程", "MET-02 缺口").id();

        assertThatThrownBy(() -> service.reject(id, 9L, "  ", false))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.PARAM_INVALID)
                .hasMessageContaining("理由");
        assertThat(repository.findById(id).orElseThrow().status()).isEqualTo(SuggestionState.PENDING);

        CourseUpdateSuggestion rejected = service.reject(id, 9L, "与现有课程重复", false);
        assertThat(rejected.status()).isEqualTo(SuggestionState.REJECTED);
        assertThat(rejected.rejectReason()).isEqualTo("与现有课程重复");
        assertThat(repository.findById(id)).get()
                .extracting(CourseUpdateSuggestion::rejectReason)
                .isEqualTo("与现有课程重复");
    }

    @Test
    @DisplayName("自批：40301（plan 6.2 自批=无权限，不是状态冲突）")
    void selfApprovalRejected() {
        long id = submit("建议增加云原生课程", "MET-02 缺口").id();

        assertThatThrownBy(() -> service.approve(id, 88L, false))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NO_PERMISSION);
        assertThatThrownBy(() -> service.reject(id, 88L, "不同意", false))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NO_PERMISSION);
        // 被拒后仍是待审批，且没有写入半个审批人
        assertThat(repository.findById(id)).get()
                .extracting(CourseUpdateSuggestion::status, CourseUpdateSuggestion::approverId)
                .containsExactly(SuggestionState.PENDING, null);
    }

    @Test
    @DisplayName("超管自批：selfApprovalAllowed=true 时通过并记录审批人（v3.12）")
    void selfApprovalAllowedForSuperAdmin() {
        long id = submit("建议增加云原生课程", "MET-02 缺口").id();

        CourseUpdateSuggestion approved = service.approve(id, 88L, true);
        assertThat(approved.status()).isEqualTo(SuggestionState.APPROVED);
        assertThat(approved.approverId()).isEqualTo(88L);
        // 审批留痕照旧（AC-32）：审批人与提交人相同这件事本身要记下来
        assertThat(repository.findById(id)).get()
                .extracting(CourseUpdateSuggestion::proposerId, CourseUpdateSuggestion::approverId)
                .containsExactly(88L, 88L);
    }

    @Test
    @DisplayName("终态不可改判：重复审批 40901")
    void terminalStateCannotBeRedecided() {
        long id = submit("建议增加云原生课程", "MET-02 缺口").id();
        service.approve(id, 9L, false);

        assertThatThrownBy(() -> service.reject(id, 10L, "改主意了", false))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.STATE_CONFLICT);
        assertThat(repository.findById(id).orElseThrow().status()).isEqualTo(SuggestionState.APPROVED);
    }

    @Test
    @DisplayName("建议不存在：40401，不静默当成审批成功")
    void unknownSuggestionRejected() {
        assertThatThrownBy(() -> service.approve(9999L, 9L, false))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NOT_FOUND);
        assertThatThrownBy(() -> service.reject(9999L, 9L, "理由", false))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NOT_FOUND);
    }

    private CourseUpdateSuggestion submit(String content, String basis) {
        return service.submit(100L, 88L, content, basis, null, "MET-02");
    }
}
