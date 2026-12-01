package com.njuit.ti.resource.interfaces.dto;

import java.util.List;

/**
 * 课程分页视图（`GET /courses`；plan 6.2 的 `{list, total}`；tasks 4.5.2）。
 *
 * <p>`total` 是**筛选后的总条数**，不是本页条数——分页器据此算总页数，
 * 拿本页条数会永远显示 1 页。
 */
public record CoursePageVO(List<CourseVO> list, long total) {

    public CoursePageVO {
        list = List.copyOf(list);
    }
}
