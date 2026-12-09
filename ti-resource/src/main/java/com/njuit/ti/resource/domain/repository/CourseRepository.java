package com.njuit.ti.resource.domain.repository;

import com.njuit.ti.resource.domain.Course;

import java.util.List;
import java.util.Optional;

/**
 * 课程仓储端口（`course` 聚合根；REQ-23）。
 *
 * <p>调用点：tasks 3.6.2 `CourseService`（课程 CRUD + 状态流转）、4.5.9（删除）。
 * **`softDelete` 不是物理删除**：停开仍是状态变更，删除是「整门课退出课程体系」——
 * 后者置 `is_deleted=1`，行保留。运行账号对 `course` 只有 `SELECT / INSERT / UPDATE`
 * （`V3` §F），`D-41` 的物理删除白名单里只有 `sys_user_role`；`V15` 不存在，
 * 也不需要存在。
 *
 * <p>唯一键 `uk_course_name (name, is_deleted)`：课名重复不建第二行；**已软删的同名
 * 也算占用**（`(name, is_deleted)` 只容一条已删记录，DBD-04），故「删了再建同名」会被拒。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface CourseRepository {

    /** 调用方：tasks 3.6.2（编辑前读取 / 停开前校验）、4.5.9（删除前校验存在性）。 */
    Optional<Course> findById(long courseId);

    /** 调用方：tasks 3.6.2（课程列表；统计报表按课程汇总也走这里）。已软删的不在其中。 */
    List<Course> findAll();

    /**
     * 新建或整体回写（主键为空即新建，实现侧回填 id）。
     *
     * <p>调用方：tasks 3.6.2（新增 / 编辑 / 状态流转后回写）。
     */
    Course save(Course course);

    /**
     * 软删课程（tasks 4.5.9；AC-74）。
     *
     * @return 是否真的删掉了一行；`false` 表示课程不存在或已删除——调用方必须翻成
     *         `404/40401`，不能当成功返回（否则界面显示「已删除」而什么都没发生）
     */
    boolean softDelete(long courseId);
}
