package com.njuit.ti.resource.domain.repository;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.domain.Course;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link CourseRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>唯一键 `uk_course_name (name, is_deleted)`：同名课程按 40901 拒，不静默覆盖——
 * 覆盖会让「同名课程其实是两门课」这种情况在演示时看不出来，而覆盖率的分母会被合并。
 *
 * <p>没有删除方法：停开是状态变更（3.6.2），替身也就没有 `remove`，避免用例「顺手删课」
 * 把历史数据一起抹掉后仍然全绿。
 */
public final class InMemoryCourseRepository implements CourseRepository {

    private final Map<Long, Course> rows = new LinkedHashMap<>();
    private long sequence = 0;

    @Override
    public Optional<Course> findById(long courseId) {
        return Optional.ofNullable(rows.get(courseId));
    }

    @Override
    public List<Course> findAll() {
        return new ArrayList<>(rows.values());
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

    private void assertNameAbsent(long selfId, Course candidate) {
        for (Course existing : rows.values()) {
            if (existing.id() == selfId) {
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
        sequence = 0;
        return this;
    }
}
