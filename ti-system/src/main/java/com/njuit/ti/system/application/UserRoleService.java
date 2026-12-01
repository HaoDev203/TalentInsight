package com.njuit.ti.system.application;

import com.njuit.ti.common.enums.PermissionCode;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.system.domain.AccessLevel;
import com.njuit.ti.system.domain.FunctionPermissionMatrix;
import com.njuit.ti.system.domain.repository.SysRoleRepository;
import com.njuit.ti.system.domain.repository.SysUserRepository;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;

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
@Service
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

    /** 某账号当前的角色集（4.7.2 的账号列表要展示）。 */
    public Set<RoleCode> rolesOf(long userId) {
        return users.findRoles(userId);
    }

    /**
     * 角色集 → 该账号将持有的**权限点全集**（tasks 4.7.2 的冲突校验前置）。
     *
     * <p>2.4.18 的持有冲突校验吃的是权限点而不是角色：冲突的本质是「同一个账号同时握住两类核心
     * 权限」，角色只是达成它的路径。故这里按矩阵把 ● 展开成权限点，再交给校验器。
     *
     * <p>**只算 ●**：○（需申请）与 △（待确认）当前并未真正生效，算进来会把「正在申请」误判成
     * 「已获授」，一个合规的申请单会被 40901 拦住。
     */
    public Set<PermissionCode> heldPermissions(Set<RoleCode> heldRoles) {
        if (heldRoles == null || heldRoles.isEmpty()) {
            return Set.of();
        }
        Set<PermissionCode> held = EnumSet.noneOf(PermissionCode.class);
        for (PermissionCode permission : PermissionCode.values()) {
            for (RoleCode role : heldRoles) {
                if (matrix.levelOf(role, permission) == AccessLevel.WRITE) {
                    held.add(permission);
                    break;
                }
            }
        }
        return held;
    }
}
