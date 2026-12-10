package com.njuit.ti.system.application;

import com.njuit.ti.common.enums.PermissionCode;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.system.domain.AccessLevel;
import com.njuit.ti.system.domain.FunctionPermissionMatrix;
import com.njuit.ti.system.domain.SysUser;
import com.njuit.ti.system.domain.repository.InMemorySysRoleRepository;
import com.njuit.ti.system.domain.repository.InMemorySysUserRepository;
import com.njuit.ti.system.domain.repository.SysRoleRepository;
import com.njuit.ti.system.domain.repository.SysUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 3.9.1：用户角色服务与功能权限矩阵（SCN-09、REQ-33、AC-40、OI-18）。
 *
 * <p>验证的是**矩阵里的事实**（spec 4.4），不是发明权限：6 角色逐一用代表功能点断言；
 * △ 两格（教师·紧缺查看、教师·技能点维护）默认拒绝、经配置开关放开（读法第 2 条）。
 * 角色分配走全量替换（授权界面「勾完提交」，收回权限即取消勾选）。
 */
@DisplayName("3.9.1 用户角色服务（REQ-33 · AC-40）")
class UserRoleServiceTest {

    private static final String HASH = "$2a$10$" + "a".repeat(53);

    private final SysUserRepository users = new InMemorySysUserRepository();
    private final SysRoleRepository roles = new InMemorySysRoleRepository();
    private final UserRoleService service = new UserRoleService(users, roles, new FunctionPermissionMatrix());

    @Test
    @DisplayName("五角色逐一：各自代表功能点的级别与 spec 4.4 一致（AC-40）")
    void sixRolesAccessMatrix() {
        // 系统管理员：可维护用户角色，不可看业务数据（处理台账仅 ○ 只读）
        assertThat(service.levelOf(RoleCode.SYS_ADMIN, PermissionCode.USER_ROLE_MAINTAIN)).isEqualTo(AccessLevel.WRITE);
        assertThat(service.levelOf(RoleCode.SYS_ADMIN, PermissionCode.QUALITY_CONTROL)).isEqualTo(AccessLevel.DENY);
        // 审计员：仅审计日志只读，无任何 ●
        assertThat(service.levelOf(RoleCode.AUDITOR, PermissionCode.AUDIT_LOG_VIEW)).isEqualTo(AccessLevel.WRITE);
        assertThat(service.levelOf(RoleCode.AUDITOR, PermissionCode.ISSUE_LEDGER_VIEW)).isEqualTo(AccessLevel.READ);
        // v3.22 起「安全管理员」角色已删：GRANT_APPROVE / SECURITY_POLICY_CONFIGURE 在矩阵中仍留行，
        // 但五列全 DENY（权限点不撤、只是无持有者）。拿审计员与超管各断一次，防止有人「顺手
        // 把安全策略权限补给现有角色」——那正是删角色时要避免的提权路径。
        assertThat(service.levelOf(RoleCode.AUDITOR, PermissionCode.SECURITY_POLICY_CONFIGURE)).isEqualTo(AccessLevel.DENY);
        assertThat(service.levelOf(RoleCode.SYS_ADMIN, PermissionCode.SECURITY_POLICY_CONFIGURE)).isEqualTo(AccessLevel.DENY);
        assertThat(service.levelOf(RoleCode.SYS_ADMIN, PermissionCode.GRANT_APPROVE)).isEqualTo(AccessLevel.PENDING);
        // 专业负责人：课程审批、建议审批可写
        assertThat(service.levelOf(RoleCode.MAJOR_LEADER, PermissionCode.SUGGESTION_APPROVE)).isEqualTo(AccessLevel.WRITE);
        // 教师：可提交建议，不可生成报告
        assertThat(service.levelOf(RoleCode.TEACHER, PermissionCode.SUGGESTION_SUBMIT)).isEqualTo(AccessLevel.WRITE);
        assertThat(service.levelOf(RoleCode.TEACHER, PermissionCode.REPORT_GENERATE)).isEqualTo(AccessLevel.DENY);
        // 数据分析员：采集治理全可写
        assertThat(service.levelOf(RoleCode.DATA_ANALYST, PermissionCode.DATA_IMPORT)).isEqualTo(AccessLevel.WRITE);
        assertThat(service.levelOf(RoleCode.DATA_ANALYST, PermissionCode.POSITION_NORMALIZE)).isEqualTo(AccessLevel.WRITE);
    }

    @Test
    @DisplayName("△ 两格默认拒绝（OI-18），可由配置开关放开")
    void pendingCellsDefaultDenyButConfigurable() {
        // 教师·紧缺查看、教师·技能点维护默认都不放行
        assertThat(service.allows(RoleCode.TEACHER, PermissionCode.SHORTAGE_VIEW, Set.of())).isFalse();
        assertThat(service.allows(RoleCode.TEACHER, PermissionCode.COURSE_MAINTAIN, Set.of())).isFalse();

        Set<PermissionCode> overrides = EnumSet.of(PermissionCode.SHORTAGE_VIEW);
        assertThat(service.allows(RoleCode.TEACHER, PermissionCode.SHORTAGE_VIEW, overrides)).isTrue();
        // 开关只放开列进来的那格，另一格仍拒绝
        assertThat(service.allows(RoleCode.TEACHER, PermissionCode.COURSE_MAINTAIN, overrides)).isFalse();
    }

    @Test
    @DisplayName("角色全量分配：6 角色可一次授予，收回即取消勾选")
    void assignRolesReplacesAll() {
        SysUser saved = users.save(new SysUser(null, "teacher01", "张老师", HASH, "计算机系", "南京"));

        service.assignRoles(saved.id(), EnumSet.allOf(RoleCode.class));

        assertThat(users.findRoles(saved.id())).containsExactlyInAnyOrder(RoleCode.values());
        service.assignRoles(saved.id(), EnumSet.of(RoleCode.TEACHER));
        assertThat(users.findRoles(saved.id())).containsExactly(RoleCode.TEACHER);
    }

    @Test
    @DisplayName("账号至少持一个角色，空角色集被拒（REQ-33）")
    void emptyRolesRejected() {
        SysUser saved = users.save(new SysUser(null, "user02", "用户", HASH, null, null));

        assertThatThrownBy(() -> service.assignRoles(saved.id(), Set.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("至少").hasMessageContaining("角色");
    }

    @Test
    @DisplayName("按账号判定功能权限：读该账号的角色集，而非调用方自报")
    void canAccessUsesStoredRoles() {
        SysUser teacher = users.save(new SysUser(null, "teacher03", "李老师", HASH, null, null));
        service.assignRoles(teacher.id(), EnumSet.of(RoleCode.TEACHER));

        assertThat(service.canAccess(teacher.id(), PermissionCode.SUGGESTION_SUBMIT, Set.of())).isTrue();
        assertThat(service.canAccess(teacher.id(), PermissionCode.REPORT_GENERATE, Set.of())).isFalse();
    }
}
