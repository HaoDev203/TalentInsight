package com.njuit.ti.resource.interfaces.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 课程新建/修改请求（`POST /courses`、`PUT /courses/{id}`；plan 6.2；tasks 3.10.4）。
 *
 * <p>status 由服务端按 P-50 裁决校验（只禁直接改 PLANNED），不在此判。
 */
public record CourseRequest(
        String code,
        @NotBlank(message = "课程名称不能为空") String name,
        @NotBlank(message = "适用专业不能为空") String major,
        Integer credit,
        Integer hours,
        String status) {
}
