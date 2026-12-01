package com.njuit.ti.resource.application;

import com.njuit.ti.common.enums.TagType;
import com.njuit.ti.resource.domain.CoverageCalculator;
import com.njuit.ti.resource.domain.KnowledgePoint;
import com.njuit.ti.resource.domain.ProjectCase;
import com.njuit.ti.resource.domain.SkillTagRef;
import com.njuit.ti.resource.domain.repository.InMemoryKnowledgePointRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 知识技能点维护（tasks 3.6.3/3.6.4；SCN-06、REQ-23、AC-59、D-32）。
 *
 * <p>三点：一技能点可挂多个课程标签；未关联标签要给可展示标记（不是空白）；
 * 未关联者不进覆盖率分母——分母口径直接复用 2.4.14 的 {@link CoverageCalculator}，
 * 服务只负责把领域事实说清楚，不另写一套「算不算」的判断。
 */
class KnowledgePointServiceTest {

    private InMemoryKnowledgePointRepository repository;
    private KnowledgePointService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryKnowledgePointRepository();
        service = new KnowledgePointService(repository);
    }

    private static KnowledgePoint point(String code, String name, SkillTagRef... tags) {
        return new KnowledgePoint(null, 1L, code, name, List.of(tags));
    }

    private static SkillTagRef courseTag(long id) {
        return new SkillTagRef(id, TagType.COURSE);
    }

    @Test
    @DisplayName("一个技能点可挂多个课程标签")
    void multipleTagsAllowed() {
        KnowledgePoint saved = service.create(point("KP-JA-01", "微服务拆分",
                courseTag(301L), courseTag(302L), courseTag(303L)));

        assertThat(saved.skillTags()).hasSize(3);
        assertThat(repository.findById(saved.id()).orElseThrow().skillTags()).hasSize(3);
    }

    @Test
    @DisplayName("外部技能标签被拒：类型校验复用领域，服务不重复判断")
    void externalTagRejectedByDomain() {
        SkillTagRef external = new SkillTagRef(901L, TagType.EXTERNAL);

        assertThatThrownBy(() -> service.create(point("KP-JA-01", "微服务拆分", external)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("课程技能标签");
    }

    @Test
    @DisplayName("未关联标签：返回显式标记，UI 不显示空白")
    void untaggedHasExplicitMarker() {
        KnowledgePoint saved = service.create(point("KP-JA-02", "需求沟通"));

        KnowledgePointService.PointView view = service.describe(saved.id());

        assertThat(view.linked()).isFalse();
        assertThat(view.marker()).isEqualTo("未关联标签");
        assertThat(view.tagCount()).isZero();
    }

    @Test
    @DisplayName("未关联标签不进覆盖率分母（与 2.4.14 计算器同口径）")
    void untaggedExcludedFromDenominator() {
        KnowledgePoint tagged = service.create(point("KP-JA-01", "微服务拆分", courseTag(301L)));
        service.create(point("KP-JA-02", "需求沟通"));

        var report = new CoverageCalculator().calculate(repository.findAll(), List.<ProjectCase>of());

        assertThat(report.total()).isEqualTo(1);
        assertThat(report.uncovered()).extracting(CoverageCalculator.CoverageReport.UncoveredPoint::kpCode)
                .containsExactly("KP-JA-01");
    }

    @Test
    @DisplayName("按课程查询只返该课程的技能点")
    void listsByCourse() {
        service.create(point("KP-JA-01", "微服务拆分", courseTag(301L)));
        repository.save(new KnowledgePoint(null, 2L, "KP-FE-01", "前端工程化", List.of(courseTag(302L))));

        assertThat(service.listByCourse(1L)).hasSize(1);
        assertThat(service.listByCourse(2L)).hasSize(1);
    }
}
