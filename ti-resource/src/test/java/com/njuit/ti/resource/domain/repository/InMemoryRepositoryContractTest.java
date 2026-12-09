package com.njuit.ti.resource.domain.repository;

import com.njuit.ti.common.enums.CourseStatus;
import com.njuit.ti.common.enums.ProjectResourceType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.resource.domain.CaseKnowledgePoint;
import com.njuit.ti.resource.domain.Course;
import com.njuit.ti.resource.domain.CourseUpdateSuggestion;
import com.njuit.ti.resource.domain.KnowledgePoint;
import com.njuit.ti.resource.domain.ProjectCase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.5.2：资源域内存替身的契约。
 *
 * <p>重点三条：唯一键按各自业务键判（课程名 / 课程内编码 / 案例-技能点对）、
 * 覆盖率的分母**不能**在替身层被提前过滤（否则 AC-61 的 118/120 算不出来）、
 * 审批后的留痕字段不因「重建」而丢失。
 */
@DisplayName("2.5.2 资源域内存替身（业务唯一键 · 分母完整）")
class InMemoryRepositoryContractTest {

    @Nested
    @DisplayName("CourseRepository")
    class Courses {

        @Test
        @DisplayName("同名课程（uk_course_name）抛 40901")
        void duplicateNameRejected() {
            InMemoryCourseRepository repository = new InMemoryCourseRepository();
            repository.save(course("Java程序设计"));

            assertThatThrownBy(() -> repository.save(course("Java程序设计")))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("停开是状态变更，行仍在（历史数据可查）")
        void suspendKeepsRow() {
            InMemoryCourseRepository repository = new InMemoryCourseRepository();
            Course saved = repository.save(course("Java程序设计"));

            repository.save(new Course(saved.id(), saved.name(), saved.major(), saved.credit(),
                    saved.hours(), CourseStatus.SUSPENDED));

            assertThat(repository.findById(saved.id()).orElseThrow().status())
                    .isEqualTo(CourseStatus.SUSPENDED);
            assertThat(repository.findAll()).hasSize(1);
        }
    }

    @Nested
    @DisplayName("KnowledgePointRepository")
    class KnowledgePoints {

        @Test
        @DisplayName("同课程下编码唯一，跨课程可重名")
        void codeIsScopedByCourse() {
            InMemoryKnowledgePointRepository repository = new InMemoryKnowledgePointRepository();
            repository.save(point(1L, "KP-GE-01"));

            assertThatThrownBy(() -> repository.save(point(1L, "KP-GE-01")))
                    .isInstanceOf(BusinessException.class);
            assertThat(repository.save(point(2L, "KP-GE-01")).courseId()).isEqualTo(2L);
        }

        @Test
        @DisplayName("findAll 含未关联标签的点：分母口径只在 2.4.14 判一次")
        void findAllKeepsUntaggedPoints() {
            InMemoryKnowledgePointRepository repository = new InMemoryKnowledgePointRepository();
            repository.save(point(1L, "KP-GE-01"));

            assertThat(repository.findAll()).hasSize(1);
            assertThat(repository.findAll().get(0).isTagged()).isFalse();
        }
    }

    @Nested
    @DisplayName("ProjectCaseRepository")
    class ProjectCases {

        @Test
        @DisplayName("同案例重复关联同一技能点（uk_case_kp）抛 40901")
        void duplicateLinkRejected() {
            InMemoryProjectCaseRepository repository = new InMemoryProjectCaseRepository();

            assertThatThrownBy(() -> repository.save(projectCase(100L,
                    new CaseKnowledgePoint(1L, 10L, 100L), new CaseKnowledgePoint(2L, 10L, 100L))))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("按技能点可跨课程检索到案例")
        void searchByKnowledgePoint() {
            InMemoryProjectCaseRepository repository = new InMemoryProjectCaseRepository();
            repository.save(projectCase(100L, new CaseKnowledgePoint(1L, 10L, 100L)));
            repository.save(projectCase(200L, new CaseKnowledgePoint(2L, 11L, 200L)));

            assertThat(repository.findByKnowledgePoint(100L)).hasSize(1);
        }
    }

    @Nested
    @DisplayName("CourseUpdateSuggestionRepository")
    class Suggestions {

        @Test
        @DisplayName("审批后回写不丢留痕：审批人与审批时间都在")
        void approvalKeepsTrail() {
            InMemoryCourseUpdateSuggestionRepository repository =
                    new InMemoryCourseUpdateSuggestionRepository();
            CourseUpdateSuggestion saved = repository.save(suggestion());

            saved.approve(99L, false);
            repository.save(saved);

            CourseUpdateSuggestion reloaded = repository.findById(saved.id()).orElseThrow();
            assertThat(reloaded.approverId()).isEqualTo(99L);
            assertThat(reloaded.approvedAt()).isNotNull();
        }
    }

    // ---------------------------------------------------------------- fixtures

    private static Course course(String name) {
        return new Course(null, name, "软件工程", new BigDecimal("4.0"), 64, CourseStatus.ACTIVE);
    }

    private static KnowledgePoint point(long courseId, String code) {
        return new KnowledgePoint(null, courseId, code, "面向对象基础", List.of());
    }

    private static ProjectCase projectCase(long caseId, CaseKnowledgePoint... links) {
        return new ProjectCase(caseId, "校园招聘系统", ProjectResourceType.CODE_PROJECT,
                "case.zip", "/data/case/case.zip", "application/zip", 2048L, "招聘",
                9L, LocalDateTime.of(2026, 11, 28, 10, 0), List.of(links));
    }

    private static CourseUpdateSuggestion suggestion() {
        return new CourseUpdateSuggestion(null, 1L, 7L, "增加 Spring Boot 章节",
                "MET-07 显示该技能需求上升", null, "MET-07");
    }
}
