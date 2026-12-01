package com.njuit.ti.system.interfaces.dto;

/**
 * 登录请求（plan 6.2/7.1；tasks 3.10.6）。密码只在此处以明文出现，进入领域即转 BCrypt 校验。
 */
public record LoginRequest(String username, String password) {
}
