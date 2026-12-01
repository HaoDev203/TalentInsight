package com.njuit.ti.resource.domain.repository;

import com.njuit.ti.common.enums.SuggestionState;
import com.njuit.ti.resource.domain.CourseUpdateSuggestion;

import java.util.List;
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

    /**
     * 按课程 + 状态列出建议（`GET /course-suggestions`；plan 6.2；tasks 4.5.6）。
     *
     * <p><b>两个条件都可空</b>，空表示不限：`courseId=null` 是「全部课程」，
     * `status=null` 是「全部状态」。不用两个方法表达，是因为「只按状态筛」也合理，
     * 拆成 `findByCourse` / `findByStatus` 之后必然还会要 `findByCourseAndStatus`。
     *
     * <p>排序交给端口实现（按提交时间倒序），本层不排：分页之下在服务层排序毫无意义。
     *
     * <p>2026-12-01 增量补入（tasks P-64）：原端口只有 `findById` + `save`——
     * 3.7.2 的提交/审批不需要列表，而 4.5.6 的 `GET` 必须有。加法新增，未改已有签名。
     */
    List<CourseUpdateSuggestion> find(Long courseId, SuggestionState status);
}
