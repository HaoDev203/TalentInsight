package com.njuit.ti.resource.application;

import com.njuit.ti.common.enums.ProjectResourceType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.storage.FileStorage;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.domain.CaseKnowledgePoint;
import com.njuit.ti.resource.domain.CoverageCalculator;
import com.njuit.ti.resource.domain.KnowledgePoint;
import com.njuit.ti.resource.domain.ProjectCase;
import com.njuit.ti.resource.domain.SkillTagRef;
import com.njuit.ti.resource.domain.repository.InMemoryKnowledgePointRepository;
import com.njuit.ti.resource.domain.repository.InMemoryProjectCaseRepository;
import com.njuit.ti.resource.infra.storage.FakeFileStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 项目案例（tasks 3.6.5/3.6.6；SCN-06、REQ-24、AC-30/AC-60、DC-09、D-32）。
 *
 * <p>四条：零关联提交被拒；跨课程检索命中（同一案例关联两门课的技能点，从任一门都能查到）；
 * 无文件的案例不计覆盖；下载只返短时令牌地址，不返磁盘路径。
 */
class ProjectCaseServiceTest {

    private InMemoryKnowledgePointRepository points;
    private InMemoryProjectCaseRepository cases;
    private FakeFileStorage storage;
    private ProjectCaseService service;

    @BeforeEach
    void setUp() {
        points = new InMemoryKnowledgePointRepository();
        cases = new InMemoryProjectCaseRepository();
        storage = new FakeFileStorage();
        service = new ProjectCaseService(cases, points, storage);
    }

    private KnowledgePoint point(long courseId, String code) {
        return points.save(new KnowledgePoint(null, courseId, code, code,
                List.of(new SkillTagRef(301L, com.njuit.ti.common.enums.TagType.COURSE))));
    }

    private ProjectCase projectCase(List<Long> pointIds, String path, long size) {
        List<CaseKnowledgePoint> links = pointIds.stream()
                .map(id -> new CaseKnowledgePoint(null, -1L, id)).toList(); // 保存前占位，仓储分配 case id
        return new ProjectCase(null, "电商数据中台案例", ProjectResourceType.DOCUMENT,
                "case.zip", path, "application/zip", size, "数据", 9L,
                LocalDateTime.of(2026, 11, 30, 10, 0), links);
    }

    @Test
    @DisplayName("零关联提交被拒（DC-09）")
    void zeroLinksRejected() {
        assertThatThrownBy(() -> service.create(projectCase(List.of(), "/data/case.zip", 1024)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("至少 1 个");
    }

    @Test
    @DisplayName("跨课程检索：同一案例关联两门课的技能点，从任一门课都能命中")
    void crossCourseSearch() {
        KnowledgePoint back = point(1L, "KP-JA-01");
        KnowledgePoint front = point(2L, "KP-FE-01");
        service.create(projectCase(List.of(back.id(), front.id()), "/data/case.zip", 1024));

        assertThat(service.search("数据", 1L)).hasSize(1);
        assertThat(service.search("数据", 2L)).hasSize(1);
        assertThat(service.search("数据", 3L)).isEmpty();
    }

    @Test
    @DisplayName("无文件（路径空或 0 字节）的案例不计覆盖率（D-32）")
    void noFileNotCountable() {
        KnowledgePoint point = point(1L, "KP-JA-01");
        service.create(projectCase(List.of(point.id()), null, 0));

        var report = new CoverageCalculator().calculate(points.findAll(), cases.findAll());

        assertThat(report.covered()).isZero();
        assertThat(report.total()).isEqualTo(1);
    }

    @Test
    @DisplayName("下载经 FileStorage 签短时令牌，响应不含磁盘路径")
    void downloadUsesSignedTicket() {
        KnowledgePoint point = point(1L, "KP-JA-01");
        ProjectCase saved = service.create(projectCase(List.of(point.id()), "/opt/secret/case.zip", 1024));

        FileStorage.DownloadTicket ticket = service.download(saved.id());

        assertThat(ticket.token()).isNotBlank();
        assertThat(ticket.location()).doesNotContain("/opt/secret");
        assertThat(storage.paths()).containsExactly("/opt/secret/case.zip");
        assertThat(storage.ttls()).allSatisfy(ttl -> assertThat(ttl).isPositive());
    }

    @Test
    @DisplayName("无文件案例不能下载，显式 40901（不返回空令牌）")
    void downloadWithoutFileRejected() {
        KnowledgePoint point = point(1L, "KP-JA-01");
        ProjectCase saved = service.create(projectCase(List.of(point.id()), null, 0));

        assertThatThrownBy(() -> service.download(saved.id()))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.STATE_CONFLICT));
    }
}
