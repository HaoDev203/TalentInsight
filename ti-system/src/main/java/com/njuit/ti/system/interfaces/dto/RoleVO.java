package com.njuit.ti.system.interfaces.dto;

import com.njuit.ti.system.domain.SysRole;

/**
 * 角色视图（`GET /system/roles`；tasks 4.7.2、AC-40）。
 *
 * <p>`dataScope` 用中文码下发（授权范围 / 校内明细+校外聚合 / 本校及区域 / 授权范围…），
 * 与 `sys_role.data_scope` 的存储值同一个值：给枚举名会让前端再维护一份翻译表，而那份表一定会过期。
 */
public record RoleVO(
        String code,
        String name,
        String roleClass,
        String dataScope) {

    public static RoleVO of(SysRole role) {
        return new RoleVO(role.code().name(), role.name(), role.roleClass().code(),
                role.dataScope().code());
    }
}
