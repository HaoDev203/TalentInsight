package com.njuit.ti.resource.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.enums.CourseStatus;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.domain.Course;
import com.njuit.ti.resource.domain.repository.CourseRepository;
import com.njuit.ti.resource.infra.mapper.CourseMapper;
import com.njuit.ti.resource.infra.po.CoursePO;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * {@link CourseRepository} 的 MySQL 实现（tasks 5.1.4、4.5.9）。
 *
 * <p>逻辑删除由全局配置追加（{@code logic-delete-field: isDeleted}），这里不写 {@code is_deleted = 0}，
 * 手写反而会在 {@code updateById} 时漏掉。
 *
 * <p><b>`softDelete` 是「先改名、再 `deleteById`」两句</b>（v4.97）：改名腾出课名（见
 * {@link Course#tombstoneName}），删除位仍交给 `deleteById`——全局逻辑删除配置下它生成的是
 * `UPDATE course SET is_deleted=1 WHERE id=? AND is_deleted=0`，返回受影响行数，`0` 就是
 * 「已删过」，正好是接口层翻 404 的依据。不自己拼一句 `SET name=?, is_deleted=1`，是因为
 * 那样要把 `is_deleted=0` 这个条件再抄一遍，抄漏的那一次会让已删课程被反复删除且每次回成功；
 * 而两句都在调用方的事务里，「改了名、没删成」不会留下中间态。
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
            try {
                mapper.insert(po);
            } catch (DuplicateKeyException e) {
                // 插 (name, 0) 撞键，只可能是「已经有一条**活的**同名课程」——
                // 已删的同名行在 (name, 1) 上，不阻塞重建（真机 2026-12-08 实测）。
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "同名课程已存在（uk_course_name）：" + course.name());
            }
            return toDomain(mapper.selectById(po.id));
        }
        mapper.updateById(po);
        return course;
    }

    @Override
    public boolean softDelete(long courseId) {
        // 全局逻辑删除会自动滤掉 is_deleted=1，读不到即「不存在或已删过」→ 由调用方翻 404
        CoursePO current = mapper.selectById(courseId);
        if (current == null) {
            return false;
        }
        // ① 先腾名：把课名改成「原名（已删除#id）」。`uk_course_name (name, is_deleted)`
        //    上同一课名只容一条已删记录，原样保留会让「删 X → 重建 X → 再删 X」第二次
        //    撞 1062，而那门课在界面上从此永远删不掉（真机 2026-12-08 实测）
        CoursePO rename = new CoursePO();
        rename.id = courseId;
        rename.name = Course.tombstoneName(current.name, courseId);
        try {
            // 全局逻辑删除配置下，updateById 会把 isDeleted 排除出 SET 子句——
            // 正好只改名、不碰删除位（删除位留给下一步的 deleteById）
            mapper.updateById(rename);
        } catch (DuplicateKeyException e) {
            // 腾名后撞键只剩一种极端可能：有人真把另一门课起名成「X（已删除#11）」。
            // 不再是「同一课名不能重复删除」——那条路已经不存在了
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "删除被拒：腾名后的课名「%s」与库里另一门在用课程重名（uk_course_name），"
                            + "请先给那门课程改名".formatted(rename.name));
        }
        // ② 再置删除位：受影响行数 0 即并发下已被别人删掉。两句都在调用方的事务里，
        //    所以「名字改了、删除失败」不会留下中间态
        return mapper.deleteById(courseId) > 0;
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
