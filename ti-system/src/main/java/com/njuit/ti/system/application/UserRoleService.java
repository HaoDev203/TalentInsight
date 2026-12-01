package com.njuit.ti.system.application;

import com.njuit.ti.common.enums.PermissionCode;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.system.domain.AccessLevel;
import com.njuit.ti.system.domain.FunctionPermissionMatrix;
import com.njuit.ti.system.domain.repository.SysRoleRepository;
import com.njuit.ti.system.domain.repository.SysUserRepository;

import java.util.Set;
import java.util.Objects;

/**
 * 用户角色分配与功能权限判定（tasks 3.9.2；SCN-09、REQ-33、AC-40、plan 7.2）。
 *
 * <p>本类是薄编排：矩阵事实在 {@link FunctionPermissionMatrix}（spec 4.4 转录），角色集在仓储，
 * 本类只把两者接起来。**功能权限不在这里发明**：新增功能点先改 spec 矩阵与 PermissionCode，
 * 再改矩阵表；本类一行不动。
 *
 * <p>角色分配走仓储的全量替换（授权界面「勾完提交」）。账号至少一个角色的约束由仓储承载，
 * 不在本类重复判断——同一约束两处写，错误消息迟早漂移。
 *
 * <p>△ 配置开关（OI-18）由调用方传入，本类不内置放开值；默认拒绝是矩阵查询的既定行为。
 */
public final class UserRoleService {

    private final SysUserRepository users;
    private final SysRoleRepository roles;
    private final FunctionPermissionMatrix matrix;

    public UserRoleService(SysUserRepository users, SysRoleRepository roles, FunctionPermissionMatrix matrix) {
        this.users = Objects.requireNonNull(users, "账号仓储不能为空");
        this.roles = Objects.requireNonNull(roles, "角色仓储不能为空");
        this.matrix = Objects.requireNonNull(matrix, "功能权限矩阵不能为空");
    }

    /** 全量分配角色（空集合由仓储拒绝：账号至少一个角色）。 */
    public void assignRoles(long userId, Set<RoleCode> newRoles) {
        users.replaceRoles(userId, newRoles);
    }

    /** 查角色对功能的级别（供界面展示 ○/● 图标，△ 保持待确认态）。 */
    public AccessLevel levelOf(RoleCode role, PermissionCode permission) {
        return matrix.levelOf(role, permission);
    }

    /** 判定是否放行：多角色取并集，任一角色放行即放行。 */
    public boolean allows(RoleCode role, PermissionCode permission, Set<PermissionCode> pendingOverrides) {
        return matrix.allows(role, permission, pendingOverrides);
    }

    /**
     * 按账号判定功能权限：角色集从仓储读，不接受调用方自报——否则前端传一个
     * {@code MAJOR_LEADER} 就能绕过教师的功能边界。
     */
    public boolean canAccess(long userId, PermissionCode permission, Set<PermissionCode> pendingOverrides) {
        Set<RoleCode> held = users.findRoles(userId);
        for (RoleCode role : held) {
            if (matrix.allows(role, permission, pendingOverrides)) {
                return true;
            }
        }
        return false;
    }

    /** 角色是否存在（供 3.9.4 授权审批校验目标角色）。 */
    public boolean roleExists(RoleCode code) {
        return roles.findByCode(code).isPresent();
    }
}
