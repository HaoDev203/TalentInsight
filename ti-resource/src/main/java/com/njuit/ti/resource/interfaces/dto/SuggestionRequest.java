package com.njuit.ti.resource.interfaces.dto;

/**
 * 课程更新建议提交/审批请求（`POST /course-suggestions`、`.../{id}/review`；plan 6.2；tasks 3.10.4）。
 *
 * <p>提交时 basis 必填（REQ-25、AC-31）；审批时 reason 必填（驳回须说明理由，CK-58）。
 * 两类操作共用一 DTO：按非空字段区分，避免为两个端点建两个近乎同形的类。
 */
public record SuggestionRequest(
        Long courseId,
        String content,
        String basis,
        Long relatedSkillTagId,
        String relatedMetricCode,
        String decision,
        String reason) {
}
