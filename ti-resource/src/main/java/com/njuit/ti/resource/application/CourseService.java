package com.njuit.ti.resource.application;

import com.njuit.ti.common.enums.CourseStatus;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.domain.Course;
import com.njuit.ti.resource.domain.repository.CourseRepository;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * 课程维护（tasks 3.6.2；SCN-06、REQ-23、AC-29）。
 *
 * <p><b>没有 delete</b>：停开是状态变更，物理删会让引用它的历史报告与知识点失去锚点。
 *
 * <p><b>只禁一条状态边</b>（P-50 人类裁决）：spec B.7 只定义「拟新增由课程更新建议产生」，
 * 因此直接把状态改成 {@link CourseStatus#PLANNED} 是 40901；其余流转放行，
 * 不自行发明完整转移表。查询不过滤状态——停开课程的历史数据仍可查（AC-29）。
 */
@Service
public final class CourseService {

    private final CourseRepository repository;

    public CourseService(CourseRepository repository) {
        this.repository = Objects.requireNonNull(repository, "课程仓储不能为空");
    }

    public Course create(Course course) {
        if (course != null && course.status() == CourseStatus.PLANNED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "拟新增只能由课程更新建议产生，不能直接建课");
        }
        return repository.save(course);
    }

    public Optional<Course> findById(long courseId) {
        return repository.findById(courseId);
    }

    public List<Course> list() {
        return repository.findAll();
    }

    public Course changeStatus(long courseId, CourseStatus status) {
        Objects.requireNonNull(status, "目标状态不能为空");
        Course current = repository.findById(courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID, "课程不存在：%s", courseId));
        if (status == CourseStatus.PLANNED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "拟新增只能由课程更新建议产生，不能直接改状态");
        }
        return repository.save(current.withStatus(status));
    }
}
