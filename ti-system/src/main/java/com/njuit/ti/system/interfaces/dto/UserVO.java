package com.njuit.ti.system.interfaces.dto;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.system.domain.SysUser;

import java.util.List;
import java.util.Set;

/**
 * 账号视图（`GET/POST /system/users`；plan 6.2；tasks 4.7.2）。
 *
 * <p><b>没有 `passwordHash`</b>：口令哈希进了响应体，就等于把它发到了浏览器与代理日志里，
 * 而它足以离线爆破。接口层不提供任何「读回口令」的入口。
 */
public record UserVO(
        Long id,
        String username,
        String displayName,
        String dept,
        String city,
        String status,
        List<String> roles) {

    public static UserVO of(SysUser user, Set<RoleCode> roles) {
        List<String> codes = roles.stream().map(RoleCode::name).sorted().toList();
        return new UserVO(user.id(), user.username(), user.displayName(), user.dept(), user.city(),
                user.status().code(), codes);
    }
}
