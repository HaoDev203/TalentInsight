package com.njuit.ti.resource.application;

import com.njuit.ti.common.enums.CourseStatus;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.domain.Course;
import com.njuit.ti.resource.domain.repository.CourseRepository;
import com.njuit.ti.resource.domain.repository.KnowledgePointRepository;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 课程维护（tasks 3.6.2、4.5.9；SCN-06、REQ-23、AC-29、AC-74/AC-75）。
 *
 * <p><b>两个动作别混</b>（v4.96 起）：停开是**状态变更**（课程还在，历史可查）；
 * 删除是**整门课退出课程体系**（课程与它下面的技能点一起不可见，行仍保留）。
 * 改造前只有前者，「不提供物理删除」被读成「不许删」，于是误建的课没有任何出路——
 * 用户裁决「这个课程应该可以删除」后由 {@link #delete(long)} 补上。
 *
 * <p><b>删除必须级联技能点，且必须同事务</b>：技能点归属课程（`course_id NOT NULL`），
 * 只删课程行会留下一批既无入口可维护、又仍被 {@code CoverageService} 算进覆盖率分母的
 * 孤儿点；两处口径（本地计算与 `v_course_skill_coverage` 视图）会当场分叉。只成功一半
 * （课程删了、点没删）比整体失败更难收拾，因此两者必须在同一个事务里。
 *
 * <p><b>只禁一条状态边</b>（P-50 人类裁决）：spec B.7 只定义「拟新增由课程更新建议产生」，
 * 因此直接把状态改成 {@link CourseStatus#PLANNED} 是 40901；其余流转放行，
 * 不自行发明完整转移表。查询不过滤状态——停开课程的历史数据仍可查（AC-29）。
 *
 * <p><b>为什么这个类是 {@code class} 而不是 {@code final class}</b>（与同层其他服务不同）：
 * {@link #delete(long)} 要跨两个仓储做一次事务，而 Spring 的 {@code @Transactional}
 * 默认用 CGLIB 生成子类代理——**final 类无法被代理**。真机上表现为启动直接失败：
 * {@code Cannot subclass final class ...CourseService}。单测碰不到这一层：
 * 测试用内存替身直接 {@code new}，且排除了 DataSource 自动配置，事务基础设施根本没装上。
 * 改动类是这两者里更小的一个代价——另一个选项是放弃事务，那就要接受「课程删了、技能点还在」。
 */
@Service
public class CourseService {

    private final CourseRepository repository;
    private final KnowledgePointRepository points;

    public CourseService(CourseRepository repository, KnowledgePointRepository points) {
        this.repository = Objects.requireNonNull(repository, "课程仓储不能为空");
        this.points = Objects.requireNonNull(points, "技能点仓储不能为空");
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

    /**
     * 删除课程（tasks 4.5.9；AC-74）。
     *
     * <p>先软删技能点、再软删课程：顺序上先动「被级联的一方」，即使第二步失败，
     * 事务回滚也不会留下「课程没了、点还在」的中间态。
     *
     * <p>不存在或已删过 → `404/40401`。**不能**返回成功：前端会据此提示「已删除」，
     * 而实际上什么都没发生，第二次点删除的人永远得不到「它早就不在了」这个信息。
     */
    @Transactional
    public void delete(long courseId) {
        repository.findById(courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "课程不存在：%s", courseId));
        points.softDeleteByCourse(courseId);
        if (!repository.softDelete(courseId)) {
            // 上面刚查到、这里却删不动：并发下另一个请求先删掉了。显式失败，不假装成功
            throw new BusinessException(ErrorCode.NOT_FOUND, "课程不存在：%s", courseId);
        }
    }
}
