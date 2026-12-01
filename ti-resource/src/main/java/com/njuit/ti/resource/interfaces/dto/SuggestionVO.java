package com.njuit.ti.resource.interfaces.dto;

import com.njuit.ti.resource.domain.CourseUpdateSuggestion;

import java.time.LocalDateTime;

/**
 * 课程更新建议视图（`GET /course-suggestions`、`POST /{id}/review`；tasks 4.5.6、AC-31/AC-32）。
 *
 * <p>`approverId` 与 `approvedAt` 是 4.5.5 判据明写要「审批记录审批人与时间」的两列，
 * 且都由服务端填——审批人取 `AuthContext`，时间由领域在状态转移时取当前时刻，
 * 请求体里没有这两个字段，前端伪造不了「谁在什么时候批的」。
 *
 * @param status 中文码（待审批/已通过/已驳回）
 */
public record SuggestionVO(Long id, Long courseId, Long proposerId, String content, String basis,
                           Long relatedSkillTagId, String relatedMetricCode, String status,
                           Long approverId, LocalDateTime approvedAt, String rejectReason) {

    public static SuggestionVO of(CourseUpdateSuggestion suggestion) {
        return new SuggestionVO(suggestion.id(), suggestion.courseId(), suggestion.proposerId(),
                suggestion.content(), suggestion.basis(), suggestion.relatedSkillTagId(),
                suggestion.relatedMetricCode(), suggestion.status().code(),
                suggestion.approverId(), suggestion.approvedAt(), suggestion.rejectReason());
    }
}
