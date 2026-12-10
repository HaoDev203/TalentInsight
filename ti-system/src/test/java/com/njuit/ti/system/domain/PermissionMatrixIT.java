package com.njuit.ti.system.domain;

import com.njuit.ti.common.enums.PermissionCode;
import com.njuit.ti.common.enums.RoleCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 5.8.4 功能权限矩阵抽样（tasks 5.8.4；SCN-09、REQ-33/34、AC-40、BI-07、spec 4.4）。
 *
 * <p>对照 spec 4.4 的 ●○△— 逐格转录结果：{@link FunctionPermissionMatrix#levelOf} 回答
 * 「这个角色对这项功能默认是什么级别」，{@link FunctionPermissionMatrix#allows} 回答
 * 「默认能不能进」。抽样点覆盖全部 6 个角色、≥12 格，每个点独立成一个参数化用例——
 * 哪一格被改错，失败信息里能直接看到角色与功能点。
 *
 * <p><b>△ 是重点</b>（spec 4.4 读法第 2 条、OI-18）：三格 PENDING 默认<b>拒绝</b>，
 * 只有调用方把对应权限点显式放进 {@code pendingOverrides} 才放开。本测试同时断言
 * 「默认拒绝」与「可配放开」两面，避免「默认拒绝」只停留在注释里。
 *
 * <p>不启 Spring 上下文、不连库：矩阵是纯领域对象，真实库里的 {@code sys_role} 授权
 * 由 Phase 5.1 迁移与 {@code DbPrivilegeTest} 承担。
 *
 * <p>对应 tasks 5.8.4。
 */
@DisplayName("5.8.4 功能权限矩阵（6 角色抽样 · △ 默认拒绝且可配）")
class PermissionMatrixIT {

    private final FunctionPermissionMatrix matrix = new FunctionPermissionMatrix();

    /** 抽样点：17 格，覆盖 6 角色，含 ● / ○ / — 三种确定级别。 */
    private static Stream<Sample> samples() {
        return Stream.of(
                sample(RoleCode.DATA_ANALYST, PermissionCode.DATA_IMPORT, AccessLevel.WRITE),
                sample(RoleCode.DATA_ANALYST, PermissionCode.POSITION_NORMALIZE, AccessLevel.WRITE),
                sample(RoleCode.DATA_ANALYST, PermissionCode.REPORT_EXPORT, AccessLevel.WRITE),
                sample(RoleCode.SYS_ADMIN, PermissionCode.DATA_IMPORT, AccessLevel.DENY),
                sample(RoleCode.SYS_ADMIN, PermissionCode.USER_ROLE_MAINTAIN, AccessLevel.WRITE),
                sample(RoleCode.SYS_ADMIN, PermissionCode.PARAM_SCHEDULE_BACKUP, AccessLevel.WRITE),
                // v3.22 删「安全管理员」列：GRANT_APPROVE / SECURITY_POLICY_CONFIGURE 仍留行，
                // 但五列全 DENY（超管的 GRANT_APPROVE 是 PENDING，见读法第 1 条）
                sample(RoleCode.SYS_ADMIN, PermissionCode.SECURITY_POLICY_CONFIGURE, AccessLevel.DENY),
                sample(RoleCode.AUDITOR, PermissionCode.SECURITY_POLICY_CONFIGURE, AccessLevel.DENY),
                sample(RoleCode.AUDITOR, PermissionCode.AUDIT_LOG_VIEW, AccessLevel.WRITE),
                sample(RoleCode.AUDITOR, PermissionCode.ISSUE_LEDGER_VIEW, AccessLevel.READ),
                sample(RoleCode.MAJOR_LEADER, PermissionCode.MULTI_DIM_QUERY, AccessLevel.WRITE),
                sample(RoleCode.MAJOR_LEADER, PermissionCode.REPORT_GENERATE, AccessLevel.READ),
                sample(RoleCode.MAJOR_LEADER, PermissionCode.SUGGESTION_APPROVE, AccessLevel.WRITE),
                sample(RoleCode.TEACHER, PermissionCode.SUGGESTION_SUBMIT, AccessLevel.WRITE),
                sample(RoleCode.TEACHER, PermissionCode.GAP_ANALYSIS_VIEW, AccessLevel.READ),
                sample(RoleCode.TEACHER, PermissionCode.ISSUE_LEDGER_VIEW, AccessLevel.DENY));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    @DisplayName("① 每个抽样点的级别与 spec 4.4 的 ●○— 一致")
    void levelOfMatchesSpec44(Sample sample) {
        assertThat(matrix.levelOf(sample.role(), sample.permission()))
                .as("%s × %s", sample.role().displayName(), sample.permission().label())
                .isEqualTo(sample.expected());
    }

    @Test
    @DisplayName("② 抽样点 ≥12 且覆盖 6 角色；allows 与级别一致（●○ 放行、— 拒绝）")
    void samplesCoverAllSixRolesAndAllowsFollowsLevel() {
        List<Sample> list = samples().toList();

        assertThat(list).hasSizeGreaterThanOrEqualTo(12);
        assertThat(list.stream().map(Sample::role).distinct().toList())
                .as("抽样点必须覆盖 spec 4.1 的全部 6 个角色")
                .containsExactlyInAnyOrder(RoleCode.values());
        for (Sample sample : list) {
            boolean expected = sample.expected() == AccessLevel.READ
                    || sample.expected() == AccessLevel.WRITE;
            assertThat(matrix.allows(sample.role(), sample.permission(), Set.of()))
                    .as("%s × %s 的默认放行判定", sample.role().displayName(), sample.permission().label())
                    .isEqualTo(expected);
        }
    }

    @Test
    @DisplayName("③ △ 默认拒绝且标注可配：全矩阵恰 3 格 PENDING，显式 override 才放开")
    void pendingCellsAreDeniedByDefaultAndConfigurable() {
        List<Cell> pending = new ArrayList<>();
        for (PermissionCode permission : PermissionCode.values()) {
            for (RoleCode role : RoleCode.values()) {
                if (matrix.levelOf(role, permission) == AccessLevel.PENDING) {
                    pending.add(new Cell(role, permission));
                }
            }
        }

        assertThat(pending).hasSize(3).containsExactlyInAnyOrder(
                new Cell(RoleCode.TEACHER, PermissionCode.SHORTAGE_VIEW),
                new Cell(RoleCode.TEACHER, PermissionCode.COURSE_MAINTAIN),
                new Cell(RoleCode.SYS_ADMIN, PermissionCode.GRANT_APPROVE));

        for (Cell cell : pending) {
            assertThat(matrix.allows(cell.role(), cell.permission(), Set.of()))
                    .as("△ 默认拒绝：%s × %s", cell.role().displayName(), cell.permission().label())
                    .isFalse();
            assertThat(matrix.allows(cell.role(), cell.permission(), Set.of(cell.permission())))
                    .as("标注可配（OI-18）：显式 override 后才放开的 %s × %s",
                            cell.role().displayName(), cell.permission().label())
                    .isTrue();
        }
    }

    @Test
    @DisplayName("④ 矩阵逐格覆盖 21 功能 × 6 角色，无空单元格")
    void matrixCoversEveryCell() {
        assertThat(PermissionCode.values()).hasSize(21);
        // v3.22 删「安全管理员」：6 → 5。权限点仍是 21（安全策略那一行保留、五列全 DENY），
        // 所以「每格都有值」的覆盖断言不变，变的只是列数。
        assertThat(RoleCode.values()).hasSize(5);
        for (PermissionCode permission : PermissionCode.values()) {
            for (RoleCode role : RoleCode.values()) {
                assertThat(matrix.levelOf(role, permission))
                        .as("%s × %s 不得缺格", role.displayName(), permission.label())
                        .isNotNull();
            }
        }
    }

    // ------------------------------------------------------------------ 夹具

    private static Sample sample(RoleCode role, PermissionCode permission, AccessLevel expected) {
        return new Sample(role, permission, expected);
    }

    /** 一个抽样点：角色 + 功能点 + spec 4.4 期望级别。 */
    private record Sample(RoleCode role, PermissionCode permission, AccessLevel expected) {
        @Override
        public String toString() {
            return role.displayName() + " × " + permission.label() + " = " + expected;
        }
    }

    /** 一个 △ 单元格坐标（record 自带 equals，便于 containsExactlyInAnyOrder）。 */
    private record Cell(RoleCode role, PermissionCode permission) {
    }
}
