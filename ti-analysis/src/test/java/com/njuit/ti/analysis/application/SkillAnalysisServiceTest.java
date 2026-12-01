package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MetricValue;
import com.njuit.ti.analysis.domain.port.CooccurrenceReader;
import com.njuit.ti.analysis.domain.port.FakeCooccurrenceReader;
import com.njuit.ti.analysis.domain.repository.InMemoryMetricQueryRepository;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 技能分析（tasks 3.4.7/3.4.8；SCN-04、REQ-17、AC-22/AC-58、MET-02/MET-07、D-31）。
 *
 * <p>三条：热度直接复用 2.4.12 的计算器而不是重写加权；趋势用 MET-02 既有口径；
 * 关联只出**单技能 Top N**（200 岗中 80 同现 → 支持度 0.4），返回类型上不存在 N×N 矩阵。
 */
class SkillAnalysisServiceTest {

    private static final MetricFilter FILTER = MetricFilter.within(
            com.njuit.ti.analysis.domain.metric.MonthPeriod.of(2026, 7),
            com.njuit.ti.analysis.domain.metric.MonthPeriod.of(2026, 9));

    private InMemoryMetricQueryRepository repository;
    private FakeCooccurrenceReader cooccurrence;
    private SkillAnalysisService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryMetricQueryRepository();
        cooccurrence = new FakeCooccurrenceReader();
        service = new SkillAnalysisService(repository, cooccurrence);
    }

    @Test
    @DisplayName("热度复用 MET-07 计算器：满配技能 100 分、权重版本随结果带出")
    void heatReusesCalculator() {
        repository.withSkillMetrics(List.of(
                new com.njuit.ti.analysis.domain.metric.SkillHeatCalculator.SkillMetric(
                        "Java", 120, 3000, 40),
                new com.njuit.ti.analysis.domain.metric.SkillHeatCalculator.SkillMetric(
                        "COBOL", 5, 100, -10)));

        var heat = service.heat(FILTER,
                com.njuit.ti.analysis.domain.metric.SkillHeatCalculator.WeightConfig.suggested());

        assertThat(heat.items()).hasSize(2);
        assertThat(heat.items().get(0).name()).isEqualTo("Java");
        assertThat(heat.items().get(0).score()).isEqualTo(100.0);
        assertThat(heat.weights().confirmed()).isFalse();
        assertThat(heat.calculatorVersion()).isNotBlank();
    }

    @Test
    @DisplayName("趋势走 MET-02 既有口径，不在本服务重写同比公式")
    void trendUsesExistingMetric() {
        repository.withSkillTags(new MetricCalculator.SkillTagCounts(326, 300, 280, 40));

        MetricValue value = service.trend(FILTER);

        assertThat(value.value()).isEqualTo(326.0);
        assertThat(value.delta()).isNotNull();
    }

    @Test
    @DisplayName("AC-58：200 岗中 80 岗同现 → 支持度精确为 0.4")
    void cooccurrenceSupportIsPrecise() {
        cooccurrence.withRows(List.of(new CooccurrenceReader.Cooccurrence(902L, "Spring Boot", 80, 0.4)));

        List<CooccurrenceReader.Cooccurrence> rows = service.cooccurrence(901L, FILTER, 5);

        assertThat(rows).singleElement().satisfies(r -> {
            assertThat(r.count()).isEqualTo(80);
            assertThat(r.support()).isEqualTo(0.4);
        });
        assertThat(cooccurrence.lastTagId()).isEqualTo(901L);
        assertThat(cooccurrence.lastTopN()).isEqualTo(5);
    }

    @Test
    @DisplayName("Top N 可配且真的截断：入参 3 条只返回 2 条")
    void topNIsConfigurable() {
        cooccurrence.withRows(List.of(
                new CooccurrenceReader.Cooccurrence(1L, "A", 80, 0.4),
                new CooccurrenceReader.Cooccurrence(2L, "B", 40, 0.2),
                new CooccurrenceReader.Cooccurrence(3L, "C", 20, 0.1)));

        assertThat(service.cooccurrence(901L, FILTER, 2)).hasSize(2);
    }

    @Test
    @DisplayName("D-31：返回类型无矩阵字段，入参只能是单技能 id")
    void noMatrixInResultType() throws Exception {
        assertThat(Arrays.stream(SkillAnalysisService.class.getDeclaredMethods())
                .filter(m -> m.getName().equals("cooccurrence"))
                .allMatch(m -> m.getParameterCount() == 3)).isTrue();
        assertThat(Arrays.stream(CooccurrenceReader.Cooccurrence.class.getRecordComponents())
                .map(c -> c.getName()).toList())
                .containsExactly("tagId", "name", "count", "support");
    }
}
