package com.njuit.ti.resource.domain.repository;

import com.njuit.ti.resource.domain.CourseUpdateSuggestion;

import java.util.Optional;

/**
 * 课程更新建议仓储端口（`course_update_suggestion` 聚合根；REQ-25/26、AC-31/AC-32）。
 *
 * <p>调用点只有一处：tasks 3.7.2 `CourseUpdateSuggestionService`（提交 / 审批 / 驳回）。
 * 两个方法够用：取一条来审、写回（新建与状态变更都走整体回写）。
 *
 * <p>**自批（`proposer == approver`）的拦截不在本端口**：它在聚合与 `CK-57`（领域层 2.3.9
 * 已落 40301）。端口若也判一次，就出现两处口径，且报的码很容易不一致（一处 40301、
 * 一处 40901）——同一件事两个错误码，前端分流会随机走错分支。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface CourseUpdateSuggestionRepository {

    /** 调用方：tasks 3.7.2（审批前读取，含状态校验）。 */
    Optional<CourseUpdateSuggestion> findById(long suggestionId);

    /**
     * 新建或整体回写（主键为空即新建，实现侧回填 id）。
     *
     * <p>调用方：tasks 3.7.2（提交 / 审批通过 / 驳回）。
     */
    CourseUpdateSuggestion save(CourseUpdateSuggestion suggestion);
}
