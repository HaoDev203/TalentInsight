package com.njuit.ti.resource.application;

import com.njuit.ti.common.enums.CourseStatus;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.domain.Course;
import com.njuit.ti.resource.domain.KnowledgePoint;
import com.njuit.ti.resource.domain.repository.InMemoryCourseRepository;
import com.njuit.ti.resource.domain.repository.InMemoryKnowledgePointRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 课程 CRUD、状态与删除（tasks 3.6.1/3.6.2、4.5.9；SCN-06、REQ-23、AC-29、AC-74/AC-75）。
 *
 * <p>状态流转按人类裁决（P-50）：spec B.7 只说「拟新增由课程更新建议产生」，
 * 所以**唯一有依据的非法边是「直接改成 PLANNED」**（40901）；
 * ACTIVE↔SUSPENDED、PLANNED→ACTIVE 放行，完整转移表待业务裁决再收紧。
 * 停开是状态变更而非删除，历史查询仍返回该课程。
 *
 * <p><b>v4.96 起「没有 delete」这条不再成立</b>：用户裁决「这个课程应该可以删除」，
 * AC-74 要的是「课程与它下面的技能点一起从体系里消失」。故原用例 {@code noDeleteMethod}
 * （断言服务类里不存在 delete/remove 方法）已作废——它钉的是实现手段，而真正要守的是
 * **「不是物理删除」**：删除后行仍在、只是读不到。新用例 {@link #deletesCourseWithItsPoints()}
 * 断的正是这一点。
 */
class CourseServiceTest {

    private InMemoryCourseRepository repository;
    private InMemoryKnowledgePointRepository points;
    private CourseService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryCourseRepository();
        points = new InMemoryKnowledgePointRepository();
        service = new CourseService(repository, points);
    }

    private static Course course(String name, CourseStatus status) {
        return new Course(null, name, "软件工程", BigDecimal.valueOf(3), 48, status);
    }

    private static KnowledgePoint point(long courseId, String code) {
        return new KnowledgePoint(null, courseId, code, "某技能点", List.of());
    }

    @Test
    @DisplayName("创建与查询：新建课程落 ACTIVE，按 id 可读回")
    void createAndRead() {
        Course created = service.create(course("Java Web 开发", CourseStatus.ACTIVE));

        assertThat(service.findById(created.id())).isPresent();
        assertThat(service.list()).hasSize(1);
    }

    @Test
    @DisplayName("直接改成「拟新增」被拒（40901）：该状态只能由课程更新建议产生")
    void directPlannedRejected() {
        Course created = service.create(course("Java Web 开发", CourseStatus.ACTIVE));

        assertThatThrownBy(() -> service.changeStatus(created.id(), CourseStatus.PLANNED))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.STATE_CONFLICT));
    }

    @Test
    @DisplayName("创建时也不能直接给「拟新增」")
    void createPlannedRejected() {
        assertThatThrownBy(() -> service.create(course("待定课程", CourseStatus.PLANNED)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("在用 ↔ 停开可流转；停开后历史查询仍返回该课程")
    void suspendKeepsHistory() {
        Course created = service.create(course("Java Web 开发", CourseStatus.ACTIVE));

        service.changeStatus(created.id(), CourseStatus.SUSPENDED);

        assertThat(service.findById(created.id()).orElseThrow().status()).isEqualTo(CourseStatus.SUSPENDED);
        service.changeStatus(created.id(), CourseStatus.ACTIVE);
        assertThat(service.findById(created.id()).orElseThrow().status()).isEqualTo(CourseStatus.ACTIVE);
    }

    @Test
    @DisplayName("「拟新增」经建议转在用允许（不由本服务直接置 PLANNED）")
    void plannedToActiveAllowed() {
        Course planned = repository.save(course("新课程", CourseStatus.PLANNED));

        service.changeStatus(planned.id(), CourseStatus.ACTIVE);

        assertThat(service.findById(planned.id()).orElseThrow().status()).isEqualTo(CourseStatus.ACTIVE);
    }

    @Test
    @DisplayName("不存在的课程改状态抛 40001，不静默新建")
    void unknownCourseRejected() {
        assertThatThrownBy(() -> service.changeStatus(999L, CourseStatus.SUSPENDED))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
    }

    // --- 删除（AC-74 / AC-75，tasks 4.5.9） ---

    @Test
    @DisplayName("AC-74：删课程＝课程与其技能点一起从体系消失，但两行都还在（不是物理删）")
    void deletesCourseWithItsPoints() {
        Course created = service.create(course("Java 程序设计", CourseStatus.ACTIVE));
        long courseId = created.id();
        points.save(point(courseId, "KP-JAVA-01"));
        points.save(point(courseId, "KP-JAVA-02"));
        long otherCourseId = service.create(course("数据库原理", CourseStatus.ACTIVE)).id();
        points.save(point(otherCourseId, "KP-DB-01"));

        service.delete(courseId);

        // 看不见：列表、按 id、该课程的技能点都没了（AC-74 的「分母减少 2」就落在这里）
        assertThat(service.list()).extracting(Course::id).containsExactly(otherCourseId);
        assertThat(service.findById(courseId)).isEmpty();
        assertThat(points.findByCourse(courseId)).isEmpty();
        // 别的课程的技能点一个都不能少——级联只沿 course_id 走，不是「顺手清空全表」
        assertThat(points.findByCourse(otherCourseId)).hasSize(1);
        // 还在：软删与物理删的唯一区别，断不出来就等于允许了物理删
        assertThat(repository.retainedAfterDelete(courseId)).isTrue();
        assertThat(points.retainedAfterDelete(1L)).isTrue();
    }

    @Test
    @DisplayName("AC-74：删掉的课程不再计入覆盖率分母（findAll 少 2 条）")
    void deleteShrinksCoverageDenominator() {
        long courseId = service.create(course("Java 程序设计", CourseStatus.ACTIVE)).id();
        points.save(point(courseId, "KP-JAVA-01"));
        points.save(point(courseId, "KP-JAVA-02"));
        assertThat(points.findAll()).hasSize(2);

        service.delete(courseId);

        assertThat(points.findAll()).isEmpty();
    }

    @Test
    @DisplayName("删除不存在的课程 → 40401（幂等：第二次删同一 id 不能回成功）")
    void deleteUnknownRejected() {
        Course created = service.create(course("Java 程序设计", CourseStatus.ACTIVE));
        service.delete(created.id());

        assertThatThrownBy(() -> service.delete(created.id()))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("AC-75：删掉「X」之后可以重建同名课（唯一键是 (name,is_deleted)，不是 name）")
    void recreateDeletedNameAllowed() {
        Course created = service.create(course("Java 程序设计", CourseStatus.ACTIVE));
        service.delete(created.id());

        Course rebuilt = service.create(course("Java 程序设计", CourseStatus.ACTIVE));

        // 活的行是 (name, 0)，已删的是 (name, 1)——两行不同键，所以能共存。
        // 真机 2026-12-08 实测：删掉「1」之后 POST 同名返回 200（courseId=9）。
        // 这条用例的价值在于钉住「不要为了防重名而把重建也挡掉」
        assertThat(rebuilt.id()).isNotEqualTo(created.id());
        assertThat(service.list()).hasSize(1);
    }

    @Test
    @DisplayName("AC-75：同一课名可以反复建、反复删——删除不能因为旧墓碑行而失败")
    void sameNameCanBeDeletedAgainAndAgain() {
        Course first = service.create(course("Java 程序设计", CourseStatus.ACTIVE));
        service.delete(first.id());
        Course rebuilt = service.create(course("Java 程序设计", CourseStatus.ACTIVE));

        // v3.9：删掉重建的同名课程必须成功。唯一键是 (name, is_deleted)，
        // 同一课名只容一条已删记录——若删除时原样留着课名，这里就会撞 1062，
        // 而那门课在界面上从此永远删不掉（真机 2026-12-08 实测卡住的正是这一门）
        service.delete(rebuilt.id());

        assertThat(service.list()).isEmpty();
        // 腾名是真的发生了：两行都在（软删），但名字各不相同，谁也不占着「Java 程序设计」
        assertThat(repository.retainedAfterDelete(first.id())).isTrue();
        assertThat(repository.retainedAfterDelete(rebuilt.id())).isTrue();
        assertThat(repository.storedName(first.id())).startsWith("Java 程序设计（已删除#");
        assertThat(repository.storedName(rebuilt.id())).startsWith("Java 程序设计（已删除#");
        assertThat(repository.storedName(first.id())).isNotEqualTo(repository.storedName(rebuilt.id()));
    }
}
