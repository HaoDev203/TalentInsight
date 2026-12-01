package com.njuit.ti.resource.interfaces.dto;

import com.njuit.ti.resource.domain.Course;

import java.math.BigDecimal;

/**
 * 课程视图（`GET /courses`；plan 6.2；tasks 4.5.2）。
 *
 * <p>**不返回 `code`**：领域 `Course` 没有该字段（`course` 表的业务编码列未进聚合），
 * `CourseRequest.code` 目前无处安放。已登记为缺口（tasks P-64），补列走 DB-ADD，
 * 不在接口层编一个「内存自增编码」。
 *
 * @param status 中文码（在用/停开/拟新增），与库里状态列同一套对外编码
 */
public record CourseVO(Long id, String name, String major, BigDecimal credit, int hours, String status) {

    public static CourseVO of(Course course) {
        return new CourseVO(course.id(), course.name(), course.major(), course.credit(),
                course.hours(), course.status().code());
    }
}
