package com.njuit.ti.system.interfaces.dto;

import java.util.Set;

/**
 * 授权申请请求（`POST /perm-requests`；plan 6.2；tasks 3.10.6）。
 *
 * <p>申请与生效分离（D-02/plan 3.7）：本请求只提交，安全管理员二级审批后才写角色。
 */
public record RoleGrantRequest(
        Long userId,
        Set<String> roles,
        String reason) {
}
