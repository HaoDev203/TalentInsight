package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.port.FakeShortageSource;
import com.njuit.ti.analysis.domain.port.ShortageSource;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 紧缺数量与下钻（tasks 3.4.9/3.4.10；SCN-03/04、REQ-38、AC-46、OI-09、D-23）。 */
class ShortageServiceTest {

    private static final MetricFilter FILTER = MetricFilter.within(
            MonthPeriod.of(2026, 7), MonthPeriod.of(2026, 9));

    private FakeShortageSource source;
    private ShortageService service;

    @BeforeEach
    void setUp() {
        source = new FakeShortageSource();
        service = new ShortageService(source);
    }

    @Test
    @DisplayName("筛选范围内未映射外部标签计数（AC-46），并带下钻行与原文片段")
    void countsUnmappedAndDrillsDown() {
        source.withData(2, List.of(
                new ShortageSource.ShortageRow(901L, "SpringBoot2.x", 1001L, "熟悉SpringBoot2.x与Docker"),
                new ShortageSource.ShortageRow(902L, "K8s", 1002L, "了解K8s集群编排")));

        ShortageService.ShortageResult result = service.shortage(FILTER);

        assertThat(result.count()).isEqualTo(2);
        assertThat(result.reason()).isNull();
        assertThat(result.rows()).hasSize(2);
        assertThat(result.rows().get(0).postId()).isEqualTo(1001L);
        assertThat(result.rows().get(0).evidence()).contains("SpringBoot2.x");
    }

    @Test
    @DisplayName("课程标签未维护：原因非空、数量不可计算，不输出空列表冒充「无缺口」")
    void noCourseTagsStatesReason() {
        source.withState(ShortageSource.MaintenanceState.NO_COURSE_TAGS);

        ShortageService.ShortageResult result = service.shortage(FILTER);

        assertThat(result.reason()).isNotBlank().contains("课程");
        assertThat(result.count()).isNull();
        assertThat(result.rows()).isEmpty();
    }

    @Test
    @DisplayName("映射关系未维护：同样明示原因（两条路径不能合并成一个空列表）")
    void noMappingStatesReason() {
        source.withState(ShortageSource.MaintenanceState.NO_MAPPING_RULES);

        ShortageService.ShortageResult result = service.shortage(FILTER);

        assertThat(result.reason()).isNotBlank().contains("映射");
        assertThat(result.count()).isNull();
    }

    @Test
    @DisplayName("已维护但确无缺口：数量 0、原因空（与不可计算严格区分）")
    void readyWithZeroIsRealZero() {
        source.withData(0, List.of());

        ShortageService.ShortageResult result = service.shortage(FILTER);

        assertThat(result.count()).isZero();
        assertThat(result.reason()).isNull();
    }

    @Test
    @DisplayName("D-23：结果类型上没有紧缺等级/指数/状态字段")
    void noShortageLevelOrIndex() {
        assertThat(Arrays.stream(ShortageService.ShortageResult.class.getRecordComponents())
                .map(c -> c.getName()).toList())
                .containsExactly("count", "rows", "reason");
        assertThat(Arrays.stream(ShortageSource.ShortageRow.class.getRecordComponents())
                .map(c -> c.getName()).toList())
                .noneMatch(n -> n.toLowerCase().contains("level") || n.toLowerCase().contains("index"));
    }
}
