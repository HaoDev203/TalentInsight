package com.njuit.ti.system.interfaces.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.Set;

/**
 * 新建账号请求（`POST /users`；plan 6.2；tasks 3.10.6）。
 *
 * <p>password 为明文入口，服务端用 BCrypt 哈希后交给 SysUser（CK-69 只收 60 位哈希串）。
 */
public record UserRequest(
        @NotBlank(message = "登录名不能为空") String username,
        @NotBlank(message = "姓名不能为空") String displayName,
        @NotBlank(message = "初始口令不能为空")
        @Size(min = 8, max = 64, message = "口令长度需在 8~64 之间") String password,
        String dept,
        String city,
        @NotEmpty(message = "至少指定一个角色") Set<String> roles) {
}
