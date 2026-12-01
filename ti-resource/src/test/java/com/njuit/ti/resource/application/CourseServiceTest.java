package com.njuit.ti.resource.application;

import com.njuit.ti.common.enums.CourseStatus;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.domain.Course;
import com.njuit.ti.resource.domain.repository.InMemoryCourseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 课程 CRUD 与状态（tasks 3.6.1/3.6.2；SCN-06、REQ-23、AC-29）。
 *
 * <p>状态流转按人类裁决（P-50）：spec B.7 只说「拟新增由课程更新建议产生」，
 * 所以**唯一有依据的非法边是「直接改成 PLANNED」**（40901）；
 * ACTIVE↔SUSPENDED、PLANNED→ACTIVE 放行，完整转移表待业务裁决再收紧。
 * 停开是状态变更而非物理删除，历史查询仍返回该课程。
 */
class CourseServiceTest {

    private InMemoryCourseRepository repository;
    private CourseService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryCourseRepository();
        service = new CourseService(repository);
    }

    private static Course course(String name, CourseStatus status) {
        return new Course(null, name, "软件工程", BigDecimal.valueOf(3), 48, status);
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

    @Test
    @DisplayName("没有物理删除路径：服务接口不暴露 remove（编译期可见）")
    void noDeleteMethod() {
        assertThat(List.of(CourseService.class.getDeclaredMethods()).stream()
                .anyMatch(m -> m.getName().toLowerCase().contains("delete")
                        || m.getName().toLowerCase().contains("remove"))).isFalse();
    }
}
