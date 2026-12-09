package com.njuit.ti.resource.domain.repository;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.domain.Course;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * {@link CourseRepository} 的内存替身（tasks 2.5.2、4.5.9）。
 *
 * <p>唯一键 `uk_course_name (name, is_deleted)`：同名**活**课程按 40901 拒，不静默覆盖——
 * 覆盖会让「同名课程其实是两门课」这种情况在演示时看不出来，而覆盖率的分母会被合并。
 * 已软删的行不占名字（v4.97）：软删时课名被改成「原名（已删除#id）」，所以同名课程可以
 * 反复建、反复删；替身与真库共用 {@link Course#tombstoneName}，两侧才不会在
 * 「删了再建同名」这条路径上分叉。
 *
 * <p>**软删不是删除**（tasks 4.5.9）：`softDelete` 把 id 记进 `deleted`、把课名改成墓碑名，
 * 但 `rows` 里的行**不会被移掉**，读路径（`findById` / `findAll`）自己过滤。这样「行还在、
 * 只是看不见」与 MySQL 的 `is_deleted=1` 同语义，`retainedAfterDelete` 才断得出来
 * ——直接把行从 `rows` 里移掉的话，「软删」和「物理删」在测试里长得一模一样。
 */
public final class InMemoryCourseRepository implements CourseRepository {

    private final Map<Long, Course> rows = new LinkedHashMap<>();
    /** 已软删的 id：行仍在 `rows` 里，只是读路径看不见。 */
    private final Set<Long> deleted = new LinkedHashSet<>();
    private long sequence = 0;

    @Override
    public Optional<Course> findById(long courseId) {
        if (deleted.contains(courseId)) {
            return Optional.empty();
        }
        return Optional.ofNullable(rows.get(courseId));
    }

    @Override
    public List<Course> findAll() {
        List<Course> visible = new ArrayList<>(rows.size());
        for (Course course : rows.values()) {
            if (!deleted.contains(course.id())) {
                visible.add(course);
            }
        }
        return visible;
    }

    @Override
    public Course save(Course course) {
        if (course == null) {
            throw new IllegalArgumentException("课程不能为空");
        }
        if (course.id() == null) {
            assertNameAbsent(0L, course);
            Course saved = new Course(++sequence, course.name(), course.major(), course.credit(),
                    course.hours(), course.status());
            rows.put(saved.id(), saved);
            return saved;
        }
        assertNameAbsent(course.id(), course);
        rows.put(course.id(), course);
        return course;
    }

    @Override
    public boolean softDelete(long courseId) {
        Course target = rows.get(courseId);
        if (target == null || deleted.contains(courseId)) {
            return false;
        }
        // 腾名（v4.97）：原名留着会占住 (name, 1)，同一课名就只能删一次（DBD-04）。
        // 命名规则与真库实现共用 Course.tombstoneName——替身若不改，用例会在
        // 「删了重建、再删」这条路径上比真库宽松，把真机的 1062 掩掉
        rows.put(courseId, new Course(courseId, Course.tombstoneName(target.name(), courseId),
                target.major(), target.credit(), target.hours(), target.status()));
        deleted.add(courseId);
        return true;
    }

    /** 仅测试用：读回库里的课名（含已软删的行），用来断「腾名」是否真的发生。 */
    public String storedName(long courseId) {
        Course row = rows.get(courseId);
        return row == null ? null : row.name();
    }

    /** 仅测试用：证明「软删后行仍在」（与物理删除的唯一区别就在这里）。 */
    public boolean retainedAfterDelete(long courseId) {
        return rows.containsKey(courseId) && deleted.contains(courseId);
    }

    private void assertNameAbsent(long selfId, Course candidate) {
        for (Course existing : rows.values()) {
            // 已软删的同名**不阻塞重建**：(name, 0) 与 (name, 1) 在唯一键上是两行，
            // 真机实测「删掉『1』之后能再建一门叫『1』的课」——替身若在这里拦，
            // 用例就会比真机更严格，反过来掩掉真正的坑（第二次删除撞键）
            if (existing.id() == selfId || deleted.contains(existing.id())) {
                continue;
            }
            if (existing.name().equals(candidate.name())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "同名课程已存在（UK-13）：" + candidate.name());
            }
        }
    }

    /** 清空已存行与自增序号（{@code @SpringBootTest} 的上下文在测试类之间复用，必须能复位）。 */
    public InMemoryCourseRepository clear() {
        rows.clear();
        deleted.clear();
        sequence = 0;
        return this;
    }
}
