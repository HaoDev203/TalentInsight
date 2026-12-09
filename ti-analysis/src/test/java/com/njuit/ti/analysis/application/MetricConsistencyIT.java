package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MetricCode;
import com.njuit.ti.analysis.domain.metric.MetricValue;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.repository.InMemoryMetricQueryRepository;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.common.enums.PositionCategory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 5.8.3 指标口径一致性（tasks 5.8.3；SCN-03、REQ-13、AC-56、BI-11）。
 *
 * <p>同一份筛选条件下，{@code /metrics/{code}}（{@link MetricQueryService#query}）与
 * {@code /metrics/batch}（{@link MetricBatchService#batch}）必须给出<b>同一个 {@link MetricValue}</b>。
 * 两者共用 {@link MetricCalculator}（BI-11「口径唯一」），本测试把这条结构保证变成可失败的断言：
 * 一旦有人给批量另写一套算法、或漏传了某个筛选维度，数值/变化量/口径版本就会分叉。
 *
 * <p><b>精简边界</b>：按用户裁决只验「单指标 ↔ 批量」两处同值，不启 HTTP、不解析导出文件
 * （导出数值的一致性由 {@code ReportFlowIT} 在报告域验证）；7 个单值指标逐一参数化跑，
 * 另加一次「首屏全量批量」逐项对拍。MET-07/MET-09 是排行类列表，单值接口显式拒绝，
 * 不在本测试射程内（由 3.3.2 已验）。用例 ④ 另补一条：带维度时 MET-04 / MET-10 两个入口
 * 必须同为不可计算、理由逐字相同（v0.68 新增的全库口径守卫不得造成新的分叉）。
 *
 * <p>每个指标用<b>两个独立但同配置</b>的 {@link InMemoryMetricQueryRepository}：
 * 若单查与批量共用一个替身实例，「同值」可能只是读到了同一个对象；分开后仍相等，
 * 才能证明是口径一致而不是共享状态。
 *
 * <p>对应 tasks 5.8.3。
 */
@DisplayName("5.8.3 指标口径一致性（单指标 / 批量同值 · BI-11）")
class MetricConsistencyIT {

    private static final MonthPeriod FROM = MonthPeriod.of(2026, 7);
    private static final MonthPeriod TO = MonthPeriod.of(2026, 9);

    /** 7 个单值指标；MET-07/09 是列表，不走 {@code MetricValue}。 */
    private static Stream<MetricCode> singleValueCodes() {
        return Stream.of(MetricCode.MET_01, MetricCode.MET_02, MetricCode.MET_03,
                MetricCode.MET_04, MetricCode.MET_06, MetricCode.MET_08, MetricCode.MET_10);
    }

    @ParameterizedTest(name = "{0}：单指标与批量同值")
    @MethodSource("singleValueCodes")
    @DisplayName("① 每个单值指标：单查 == 批量（含小数位与口径版本）")
    void singleQueryMatchesBatchForEveryMetric(MetricCode code) {
        InMemoryMetricQueryRepository singleRepo = fixture();
        InMemoryMetricQueryRepository batchRepo = fixture();
        MetricFilter filter = filter();

        MetricValue single = new MetricQueryService(singleRepo).query(code, filter);
        MetricValue inBatch = new MetricBatchService(batchRepo)
                .batch(List.of(code), filter).metrics().get(code);

        assertThat(single.value())
                .as("fixture 必须可计算，否则两边同为 null 会让「同值」变成假绿")
                .isNotNull();
        assertThat(inBatch)
                .as("%s 批量结果必须逐字段等于单指标接口（AC-56）", code.code())
                .isEqualTo(single);
        assertThat(inBatch.calculatorVersion()).isEqualTo(single.calculatorVersion()).isNotBlank();
        assertThat(singleRepo.lastFilter()).as("单指标接口透传筛选条件").isEqualTo(filter);
        assertThat(batchRepo.lastFilter()).as("批量接口透传同一筛选条件").isEqualTo(filter);
    }

    @Test
    @DisplayName("② 首屏一次批量取全部 7 项：每一项仍与单指标接口同值")
    void fullBatchMatchesEverySingleQuery() {
        List<MetricCode> codes = singleValueCodes().toList();
        MetricBatchService.MetricBatch batch =
                new MetricBatchService(fixture()).batch(codes, filter());

        assertThat(batch.metrics()).containsOnlyKeys(codes.toArray(new MetricCode[0]));
        for (MetricCode code : codes) {
            MetricValue single = new MetricQueryService(fixture()).query(code, filter());
            assertThat(batch.metrics().get(code))
                    .as("%s 全量批量值必须等于单指标接口", code.code())
                    .isEqualTo(single);
        }
    }

    @Test
    @DisplayName("③ 同值是五字段全一致：value / delta / deltaType / reason / calculatorVersion")
    void allFiveFieldsMatchBetweenSingleAndBatch() {
        InMemoryMetricQueryRepository singleRepo = fixture();
        InMemoryMetricQueryRepository batchRepo = fixture();
        MetricFilter filter = filter();

        MetricValue single = new MetricQueryService(singleRepo).query(MetricCode.MET_01, filter);
        MetricValue inBatch = new MetricBatchService(batchRepo)
                .batch(List.of(MetricCode.MET_01), filter).metrics().get(MetricCode.MET_01);

        assertThat(single.delta()).as("fixture 的同比为 (100-80)/80 = 25%").isEqualTo(25.0);
        assertThat(inBatch.value()).isEqualTo(single.value());
        assertThat(inBatch.delta()).isEqualTo(single.delta());
        assertThat(inBatch.deltaType()).isEqualTo(single.deltaType());
        assertThat(inBatch.reason()).isEqualTo(single.reason());
        assertThat(inBatch.calculatorVersion()).isEqualTo(single.calculatorVersion());
    }

    /**
     * ④ 带企业 / 岗位 / 技能维度的 {@code MET-04}、{@code MET-10}：两个入口同为不可计算。
     *
     * <p>这两项是全库口径（plan v0.68），带维度时算不出来。此处验的不是「算不出」这句话本身
     * （那是 {@code MetricBatchServiceTest.GlobalOnlyMetrics} 的事），而是**两个入口说同一句话**：
     * 一度让单项端点抛 40001、批量端点回 {@code value=null}，用户看到的结论取决于他调了哪个端点，
     * 这正是 BI-11 要禁止的分叉。断言的是五字段全等，理由字符串也逐字相同。
     */
    @Test
    @DisplayName("④ 带维度时 MET-04 / MET-10：两入口同为 uncomputable 且理由逐字相同")
    void dimensionsMakeGlobalMetricsEquallyUncomputable() {
        for (MetricCode code : List.of(MetricCode.MET_04, MetricCode.MET_10)) {
            InMemoryMetricQueryRepository singleRepo = fixture();
            InMemoryMetricQueryRepository batchRepo = fixture();
            MetricFilter sliced = slicedFilter();

            MetricValue single = new MetricQueryService(singleRepo).query(code, sliced);
            MetricValue inBatch = new MetricBatchService(batchRepo)
                    .batch(List.of(code), sliced).metrics().get(code);

            assertThat(single.value()).as("%s 带维度时不应给出数字（BI-12）", code.code()).isNull();
            assertThat(single.reason()).as("不可计算必须说清原因").contains("全库口径");
            assertThat(inBatch.reason()).as("两个入口的理由必须逐字相同").isEqualTo(single.reason());
            assertThat(inBatch).as("%s 两个入口逐字段相等（BI-11）", code.code()).isEqualTo(single);
            // 这里不断言 lastFilter：守卫命中时两个服务都不去查库（替身没记录到任何条件），
            // 这正是「不可计算就别取数」的应有表现。带维度的透传由 4.4.22 的控制器用例断言。
        }
    }

    // ------------------------------------------------------------------ 夹具

    /**
     * 一致性主用例的筛选条件：时间窗 + 区域 + 城市，<b>不带</b>企业 / 岗位 / 技能。
     *
     * <p>7 个单值指标必须全部「算得出」才验得了同值，而 MET-04 / MET-10 一带维度就按口径
     * 判为不可计算（见用例 ④）。区域与城市仍保留：它们是取数条件，不影响全库口径。
     */
    private static MetricFilter filter() {
        return new MetricFilter(FROM, TO, "江苏", "南京", null, null, null);
    }

    /** 五维全带的筛选条件（REQ-10）：只用于验证维度透传与全库口径指标的降级。 */
    private static MetricFilter slicedFilter() {
        return new MetricFilter(FROM, TO, "江苏", "南京", 3L, 7L, 11L);
    }

    /** 与 MetricBatchServiceTest 同一套非空口径输入；逐分类都配置，避免 MET-06 缺数降级。 */
    private static InMemoryMetricQueryRepository fixture() {
        InMemoryMetricQueryRepository repository = new InMemoryMetricQueryRepository()
                .withPositions(new MetricCalculator.PositionCounts(100, 80, 90))
                .withEnterprises(new MetricCalculator.EnterpriseCounts(300, 280))
                .withCities(12)
                .withSkillTags(new MetricCalculator.SkillTagCounts(326, 300, 280, 40))
                .withAiRatios(new MetricCalculator.AiRatioCounts(34, 98, 5, 28, 98))
                .withDataQuality(new MetricCalculator.DataQualityCounts(1000, 347))
                .withCityCounts(List.of(
                        new MetricCalculator.CityCount("杭州", 27),
                        new MetricCalculator.CityCount("苏州", 12)));
        for (PositionCategory category : PositionCategory.values()) {
            repository.withIndustry(category, new MetricCalculator.MonthlyIndustryCounts(100, 90));
        }
        return repository;
    }
}
