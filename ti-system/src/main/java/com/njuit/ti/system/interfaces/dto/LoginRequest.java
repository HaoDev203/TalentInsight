package com.njuit.ti.system.interfaces.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 登录请求（plan 6.2/7.1；tasks 3.10.6）。密码只在此处以明文出现，进入领域即转 BCrypt 校验。
 *
 * <p>校验注解的文案会被 `GlobalExceptionHandler` 兜成「参数校验失败: 字段名」，
 * 但中文 message 仍要写：直接调服务层（不经 MVC）时它是唯一可读的提示。
 */
public record LoginRequest(
        @NotBlank(message = "登录名不能为空") String username,
        @NotBlank(message = "口令不能为空") String password) {
}
