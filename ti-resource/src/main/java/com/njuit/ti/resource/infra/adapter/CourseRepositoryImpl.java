package com.njuit.ti.resource.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.enums.CourseStatus;
import com.njuit.ti.resource.domain.Course;
import com.njuit.ti.resource.domain.repository.CourseRepository;
import com.njuit.ti.resource.infra.mapper.CourseMapper;
import com.njuit.ti.resource.infra.po.CoursePO;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * {@link CourseRepository} 的 MySQL 实现（tasks 5.1.4）。
 *
 * <p>逻辑删除由全局配置追加（{@code logic-delete-field: isDeleted}），这里不写 {@code is_deleted = 0}，
 * 手写反而会在 {@code updateById} 时漏掉。
 */
@Profile("!test")
@Repository
public class CourseRepositoryImpl implements CourseRepository {

    private final CourseMapper mapper;

    public CourseRepositoryImpl(CourseMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<Course> findById(long courseId) {
        return Optional.ofNullable(mapper.selectById(courseId)).map(CourseRepositoryImpl::toDomain);
    }

    @Override
    public List<Course> findAll() {
        return mapper.selectList(Wrappers.<CoursePO>query().orderByAsc("id"))
                .stream().map(CourseRepositoryImpl::toDomain).toList();
    }

    @Override
    public Course save(Course course) {
        CoursePO po = toPo(course);
        if (course.id() == null) {
            mapper.insert(po);
            return toDomain(mapper.selectById(po.id));
        }
        mapper.updateById(po);
        return course;
    }

    private static Course toDomain(CoursePO po) {
        // 状态值读不出来说明库被改坏，显式失败而不是退回「在用」——退回会让停开课程重新出现在覆盖率里
        CourseStatus status = CourseStatus.of(po.status)
                .orElseThrow(() -> new IllegalStateException("course.status 取值非法：" + po.status));
        return new Course(po.id, po.name, po.major, po.credit, po.hours, status);
    }

    private static CoursePO toPo(Course course) {
        CoursePO po = new CoursePO();
        po.id = course.id();
        po.name = course.name();
        po.major = course.major();
        po.credit = course.credit();
        po.hours = course.hours();
        po.status = course.status().code();
        po.isDeleted = 0;
        return po;
    }
}
