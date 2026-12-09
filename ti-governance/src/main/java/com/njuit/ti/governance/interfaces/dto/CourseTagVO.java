package com.njuit.ti.governance.interfaces.dto;

/**
 * 课程技能标签视图（`GET /governance/tags/course-tags`；tasks 4.3.10；spec 4.4）。
 *
 * <p>只返回启用中的课程标签：`category` 是中文码值（技能 / 工具 / 工程能力），
 * 前端直接拿它做下拉分组，不再二次翻译。与 `StandardPositionVO` 同形，
 * 这样归一页与标签映射页的两个下拉可以复用同一套渲染逻辑。
 */
public record CourseTagVO(Long id, String name, String category) {
}
