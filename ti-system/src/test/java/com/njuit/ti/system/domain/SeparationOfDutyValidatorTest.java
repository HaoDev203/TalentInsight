package com.njuit.ti.system.domain;

import com.njuit.ti.common.enums.PermissionCode;
import com.njuit.ti.common.enums.RoleClass;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.4.17：三员分立（BI-07 · REQ-34 · AC-41）。
 *
 * <p>本类只回答一件事：<b>三员的核心权限有没有跨类别</b>。业务权限点的越权
 * （如系统管理员该不该看业务数据）归 3.9.2 的功能权限校验，不在这里——
 * 一个校验器判两套规则，出了问题分不清是谁放过的。
 *
 * <p>两类冲突分别对应两个错误码，刻意不统一：
 * <ul>
 *   <li><b>持有冲突</b>（同一账号同时持两类的核心权限）→ {@code 40901}：
 *       这是授权数据本身矛盾，不是调用者越权，换个人来查也是错的。</li>
 *   <li><b>执行冲突</b>（某类主体执行他类的核心权限）→ {@code 40301}：
 *       这是越权，与 2.3.18 {@code ReviewTask} 自审同码。</li>
 * </ul>
 */
@DisplayName("2.4.17 三员分立校验（BI-07 · REQ-34 · AC-41 · spec 4.4）")
class SeparationOfDutyValidatorTest {

    private final SeparationOfDutyValidator validator = new SeparationOfDutyValidator();

    // ---------- 持有冲突：三类两两组合，一条不能漏 ----------

    @Test
    @DisplayName("系统管理员 + 审计员核心权限同持 → 40901，点名 SOF-HOLD-02")
    void systemAndAuditConflict() {
        Set<PermissionCode> afterGrant = EnumSet.of(
                PermissionCode.USER_ROLE_MAINTAIN, PermissionCode.AUDIT_LOG_VIEW);

        List<SeparationOfDutyValidator.Violation> violations = validator.checkHolding(afterGrant);
        assertThat(violations).hasSize(1);
        assertThat(violations.get(0).constraintCode()).isEqualTo("SOF-HOLD-02");

        assertThatThrownBy(() -> validator.validateHolding(afterGrant))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.STATE_CONFLICT)
                .hasMessageContaining("SOF-HOLD-02");
    }

    @Test
    @DisplayName("系统管理员 + 安全管理员核心权限同持 → SOF-HOLD-01（这正是授权审批要拆两步的原因）")
    void systemAndSecurityConflict() {
        List<SeparationOfDutyValidator.Violation> violations = validator.checkHolding(
                EnumSet.of(PermissionCode.USER_ROLE_MAINTAIN, PermissionCode.GRANT_APPROVE));

        assertThat(violations).hasSize(1);
        assertThat(violations.get(0).constraintCode()).isEqualTo("SOF-HOLD-01");
    }

    @Test
    @DisplayName("安全管理员 + 审计员核心权限同持 → SOF-HOLD-03")
    void securityAndAuditConflict() {
        List<SeparationOfDutyValidator.Violation> violations = validator.checkHolding(
                EnumSet.of(PermissionCode.SECURITY_POLICY_CONFIGURE, PermissionCode.AUDIT_LOG_VIEW));

        assertThat(violations).hasSize(1);
        assertThat(violations.get(0).constraintCode()).isEqualTo("SOF-HOLD-03");
    }

    @Test
    @DisplayName("三类全持 → 三条约束全部报出，不是命中一条就返回")
    void allThreeClassesReportEveryPair() {
        Set<PermissionCode> all = EnumSet.of(
                PermissionCode.USER_ROLE_MAINTAIN,
                PermissionCode.GRANT_APPROVE,
                PermissionCode.AUDIT_LOG_VIEW);

        List<String> codes = validator.checkHolding(all).stream()
                .map(SeparationOfDutyValidator.Violation::constraintCode)
                .toList();
        assertThat(codes).containsExactly("SOF-HOLD-01", "SOF-HOLD-02", "SOF-HOLD-03");

        assertThatThrownBy(() -> validator.validateHolding(all))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("SOF-HOLD-01")
                .hasMessageContaining("SOF-HOLD-02")
                .hasMessageContaining("SOF-HOLD-03");
    }

    // ---------- 合规：单类、空集、混业务权限都不该误报 ----------

    @Test
    @DisplayName("同一类的多项核心权限不冲突（系统管理员本就该同时拥有这两项）")
    void sameClassIsLegal() {
        assertThat(validator.checkHolding(EnumSet.of(
                PermissionCode.USER_ROLE_MAINTAIN, PermissionCode.PARAM_SCHEDULE_BACKUP))).isEmpty();
    }

    @Test
    @DisplayName("空集 / 未授予任何核心权限不冲突")
    void emptyGrantIsLegal() {
        assertThat(validator.checkHolding(EnumSet.noneOf(PermissionCode.class))).isEmpty();
    }

    @Test
    @DisplayName("核心权限 + 业务权限不构成三员冲突（业务权限不参与三员划分）")
    void businessPermissionDoesNotTriggerHoldingConflict() {
        assertThat(validator.checkHolding(EnumSet.of(
                PermissionCode.AUDIT_LOG_VIEW,
                PermissionCode.DATA_IMPORT,
                PermissionCode.MULTI_DIM_QUERY))).isEmpty();
    }

    // ---------- 执行冲突：矩阵非「●」即拒 ----------

    @Test
    @DisplayName("系统管理员不得审批授权 → 40301（越权是 403 不是 409）")
    void systemAdminCannotApproveGrant() {
        List<SeparationOfDutyValidator.Violation> violations = validator.checkAction(
                RoleClass.SYSTEM, PermissionCode.GRANT_APPROVE);
        assertThat(violations).hasSize(1);
        assertThat(violations.get(0).constraintCode()).isEqualTo("SOF-ACT-GRANT_APPROVE");

        assertThatThrownBy(() -> validator.validateAction(RoleClass.SYSTEM, PermissionCode.GRANT_APPROVE))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NO_PERMISSION);
    }

    @Test
    @DisplayName("系统管理员不得查阅审计日志 → 40301（plan 7.2「不得读审计日志」）")
    void systemAdminCannotReadAuditLog() {
        assertThatThrownBy(() -> validator.validateAction(RoleClass.SYSTEM, PermissionCode.AUDIT_LOG_VIEW))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NO_PERMISSION);
    }

    @Test
    @DisplayName("安全管理员不得维护用户与角色 → 40301（plan 7.2「不得创建账号」）")
    void securityAdminCannotMaintainUsers() {
        assertThatThrownBy(() -> validator.validateAction(RoleClass.SECURITY, PermissionCode.USER_ROLE_MAINTAIN))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NO_PERMISSION);
    }

    @Test
    @DisplayName("本类核心权限可以执行：三类各一条正向断言")
    void ownCorePermissionIsAllowed() {
        assertThat(validator.checkAction(RoleClass.SYSTEM, PermissionCode.USER_ROLE_MAINTAIN)).isEmpty();
        assertThat(validator.checkAction(RoleClass.SECURITY, PermissionCode.GRANT_APPROVE)).isEmpty();
        assertThat(validator.checkAction(RoleClass.SECURITY, PermissionCode.SECURITY_POLICY_CONFIGURE)).isEmpty();
        assertThat(validator.checkAction(RoleClass.AUDIT, PermissionCode.AUDIT_LOG_VIEW)).isEmpty();
    }

    // ---------- 职责边界：业务角色与业务权限点不归本校验器 ----------

    @Test
    @DisplayName("业务角色与业务权限点都不受三员分立约束（越权归 3.9.2 功能权限校验）")
    void businessScopeIsOutOfThisValidator() {
        assertThat(validator.checkAction(RoleClass.BUSINESS, PermissionCode.DATA_IMPORT)).isEmpty();
        assertThat(validator.checkAction(RoleClass.BUSINESS, PermissionCode.GRANT_APPROVE)).isEmpty();
        assertThat(validator.checkAction(RoleClass.SYSTEM, PermissionCode.DATA_IMPORT)).isEmpty();
        assertThat(validator.checkHolding(EnumSet.of(
                PermissionCode.SUGGESTION_SUBMIT, PermissionCode.REPORT_GENERATE))).isEmpty();
    }

    // ---------- 可解释性：违规对象能直接喂给界面 ----------

    @Test
    @DisplayName("违规说明同时给出中文角色名与权限点常量名，前端可原样展示")
    void violationDetailIsExplainable() {
        SeparationOfDutyValidator.Violation holding = validator.checkHolding(
                EnumSet.of(PermissionCode.USER_ROLE_MAINTAIN, PermissionCode.AUDIT_LOG_VIEW)).get(0);

        assertThat(holding.constraintCode()).isNotBlank();
        assertThat(holding.detail())
                .contains("系统管理员")
                .contains("审计员")
                .contains("USER_ROLE_MAINTAIN")
                .contains("AUDIT_LOG_VIEW");

        SeparationOfDutyValidator.Violation action = validator.checkAction(
                RoleClass.SYSTEM, PermissionCode.GRANT_APPROVE).get(0);
        assertThat(action.detail())
                .contains("系统管理员")
                .contains("GRANT_APPROVE")
                .contains("授权审批");
    }
}
