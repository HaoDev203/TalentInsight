package com.njuit.ti.resource.application;

import com.njuit.ti.common.enums.ProjectResourceType;
import com.njuit.ti.common.enums.TagType;
import com.njuit.ti.resource.domain.CaseKnowledgePoint;
import com.njuit.ti.resource.domain.CoverageCalculator;
import com.njuit.ti.resource.domain.KnowledgePoint;
import com.njuit.ti.resource.domain.ProjectCase;
import com.njuit.ti.resource.domain.SkillTagRef;
import com.njuit.ti.resource.domain.repository.InMemoryKnowledgePointRepository;
import com.njuit.ti.resource.domain.repository.InMemoryProjectCaseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 知识技能点覆盖率（tasks 3.6.7/3.6.8；SCN-06、REQ-24、AC-61、DC-10、D-32）。
 *
 * <p>118/120 = 98.3%，且能列出未覆盖的 2 个（含 kpCode）；分母为全部**已维护且已关联课程标签**
 * 的技能点（3.6.3 的 AC-59 排除未关联者）。服务直接调 2.4.14 的 {@link CoverageCalculator}，
 * 逐值相等断言把「重写一套分母口径」挡在编译期之外。
 */
class CoverageServiceTest {

    private InMemoryKnowledgePointRepository points;
    private InMemoryProjectCaseRepository cases;
    private CoverageService service;

    @BeforeEach
    void setUp() {
        points = new InMemoryKnowledgePointRepository();
        cases = new InMemoryProjectCaseRepository();
        service = new CoverageService(points, cases, new CoverageCalculator());
    }

    private KnowledgePoint savePoint(int index, boolean tagged) {
        String prefix = index <= 99 ? "JA" : "JB";
        int number = index <= 99 ? index : index - 99;
        String code = "KP-%s-%02d".formatted(prefix, number);
        List<SkillTagRef> tags = tagged
                ? List.of(new SkillTagRef(301L, TagType.COURSE))
                : List.of();
        return points.save(new KnowledgePoint(null, 1L, code, "技能点" + index, tags));
    }

    @Test
    @DisplayName("118/120 = 98.3%，未覆盖恰 2 条且含 kpCode（AC-61）")
    void coverageRateAndUncoveredList() {
        List<Long> coveredIds = new ArrayList<>();
        for (int i = 1; i <= 120; i++) {
            coveredIds.add(savePoint(i, true).id());
        }
        List<CaseKnowledgePoint> links = coveredIds.subList(0, 118).stream()
                .map(id -> new CaseKnowledgePoint(null, -1L, id)).toList();
        cases.save(new ProjectCase(null, "综合案例", ProjectResourceType.DOCUMENT, "case.zip",
                "/data/case.zip", "application/zip", 1024, "数据", 9L,
                LocalDateTime.of(2026, 11, 30, 10, 0), links));

        CoverageCalculator.CoverageReport report = service.coverage();

        assertThat(report.covered()).isEqualTo(118);
        assertThat(report.total()).isEqualTo(120);
        assertThat(report.rate()).isEqualTo(98.3);
        assertThat(report.uncovered()).hasSize(2);
        assertThat(report.uncovered()).extracting(
                CoverageCalculator.CoverageReport.UncoveredPoint::kpCode)
                .containsExactlyInAnyOrder("KP-JB-20", "KP-JB-21");
    }

    @Test
    @DisplayName("不重写分母口径：与计算器直算逐值相等")
    void delegatesToDomainCalculator() {
        savePoint(1, true);
        savePoint(2, true);

        CoverageCalculator.CoverageReport direct = new CoverageCalculator()
                .calculate(points.findAll(), cases.findAll());

        assertThat(service.coverage()).isEqualTo(direct);
    }

    @Test
    @DisplayName("未关联标签的技能点不进分母；全不可用时 rate=null + 原因")
    void untaggedExcludedAndZeroBaseExplicit() {
        savePoint(1, false);

        CoverageCalculator.CoverageReport report = service.coverage();

        assertThat(report.total()).isZero();
        assertThat(report.rate()).isNull();
        assertThat(report.reason()).isNotBlank();
    }
}
