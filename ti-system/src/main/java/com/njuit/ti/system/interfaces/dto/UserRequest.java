package com.njuit.ti.system.interfaces.dto;

import java.util.Set;

/**
 * 新建账号请求（`POST /users`；plan 6.2；tasks 3.10.6）。
 *
 * <p>password 为明文入口，服务端用 BCrypt 哈希后交给 SysUser（CK-69 只收 60 位哈希串）。
 */
public record UserRequest(
        String username,
        String displayName,
        String password,
        String dept,
        String city,
        Set<String> roles) {
}
