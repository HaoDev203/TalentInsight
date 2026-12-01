package com.njuit.ti.resource.domain.repository;

import com.njuit.ti.resource.domain.Course;

import java.util.List;
import java.util.Optional;

/**
 * 课程仓储端口（`course` 聚合根；REQ-23）。
 *
 * <p>调用点：tasks 3.6.2 `CourseService`（课程 CRUD + 状态流转）。**没有 `delete`**：
 * 停开是状态变更（3.6.2 判据「删除为状态变更（停开），非物理删」），删课会让历史
 * 知识与覆盖率一起消失，而历史正是年度报告要引用的东西。
 *
 * <p>唯一键 `uk_course_name (name, is_deleted)`：课名重复不建第二行。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface CourseRepository {

    /** 调用方：tasks 3.6.2（编辑前读取 / 停开前校验）。 */
    Optional<Course> findById(long courseId);

    /** 调用方：tasks 3.6.2（课程列表；统计报表按课程汇总也走这里）。 */
    List<Course> findAll();

    /**
     * 新建或整体回写（主键为空即新建，实现侧回填 id）。
     *
     * <p>调用方：tasks 3.6.2（新增 / 编辑 / 状态流转后回写）。
     */
    Course save(Course course);
}
