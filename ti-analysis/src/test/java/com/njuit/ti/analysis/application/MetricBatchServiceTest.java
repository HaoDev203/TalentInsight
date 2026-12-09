package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MetricCode;
import com.njuit.ti.analysis.domain.metric.MetricValue;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.metric.PositionDetailRanker;
import com.njuit.ti.analysis.domain.repository.InMemoryMetricQueryRepository;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.common.enums.PositionCategory;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 看板首屏批量取数（tasks 3.3.3；SCN-03、REQ-13、AC-16、plan 6.2 的 {@code metrics/batch}）。
 *
 * <p>三条判据：
 * <ol>
 *   <li><b>一次取 9 项</b>——前端一次请求；服务端同一份聚合<b>只取一次</b>（MET-01 的同比与环比
 *       共用一份 {@code PositionCounts}），<b>不是逐项往返</b>；</li>
 *   <li><b>单项失败不影响其余</b>——任一指标取数或计算失败，降级为「不可计算 + 原因」，
 *       其余 8 项照常返回（BI-12：不可计算要显式，不落 0、不整屏报错）；</li>
 *   <li><b>排行类也一并返回</b>——MET-07/09 是列表，装在批量结果的独立字段里，
 *       不硬塞进 {@link MetricValue}。</li>
 * </ol>
 */
class MetricBatchServiceTest {

    private static final MonthPeriod FROM = MonthPeriod.of(2026, 7);
    private static final MonthPeriod TO = MonthPeriod.of(2026, 9);

    private InMemoryMetricQueryRepository repository;
    private MetricBatchService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryMetricQueryRepository()
                .withPositions(new MetricCalculator.PositionCounts(100, 80, 90))
                .withEnterprises(new MetricCalculator.EnterpriseCounts(300, 280))
                .withCities(12)
                .withSkillTags(new MetricCalculator.SkillTagCounts(326, 300, 280, 40))
                .withAiRatios(new MetricCalculator.AiRatioCounts(34, 98, 5, 28, 98))
                .withDataQuality(new MetricCalculator.DataQualityCounts(1000, 347))
                .withCityCounts(List.of(
                        new MetricCalculator.CityCount("杭州", 27),
                        new MetricCalculator.CityCount("苏州", 12)))
                .withIndustry(PositionCategory.SOFTWARE,
                        new MetricCalculator.MonthlyIndustryCounts(100, 90))
                .withIndustry(PositionCategory.DATA_AI,
                        new MetricCalculator.MonthlyIndustryCounts(50, 40))
                .withIndustry(PositionCategory.TEST_OPS,
                        new MetricCalculator.MonthlyIndustryCounts(10, 10))
                .withPositionDetails(List.of(new PositionDetailRanker.PositionDetail(
                        "Java 开发工程师", 120, 25.0, null, List.of("Java"), List.of("南京"))));
        service = new MetricBatchService(repository);
    }

    @Nested
    @DisplayName("一次请求取 9 项")
    class SinglePass {

        @Test
        @DisplayName("不传指标编码时取全部 9 项，且每个底层聚合只取一次")
        void loadsAllNineWithOneCallPerAggregate() {
            MetricBatchService.MetricBatch batch = service.batch(null, MetricFilter.within(FROM, TO));

            assertThat(batch.metrics()).containsOnlyKeys(
                    MetricCode.MET_01, MetricCode.MET_02, MetricCode.MET_03, MetricCode.MET_04,
                    MetricCode.MET_06, MetricCode.MET_08, MetricCode.MET_10);
            assertThat(batch.skillHeat()).isNotNull();
            assertThat(batch.positionRanking()).hasSize(1);
            // 11 = 6 个单值聚合（positions / enterprises / skillTags / aiRatios / cities / dataQuality）
            //      + MET-06 的三分类 + MET-07/09 的两个列表
            assertThat(repository.queryCount())
                    .as("同一聚合不得因多个指标而重复取数（不是逐项往返）")
                    .isEqualTo(11);
        }

        @Test
        @DisplayName("只取两个指标时只查它们需要的聚合，不顺手查全部")
        void fetchesOnlyRequestedAggregates() {
            service.batch(List.of(MetricCode.MET_01, MetricCode.MET_04), MetricFilter.within(FROM, TO));

            // MET-01 → positions；MET-04 → enterprises（本卡片的城市数与赛道分布走各自接口）
            assertThat(repository.queryCount()).isEqualTo(2);
        }

        @Test
        @DisplayName("重复传入同一指标不会重复取数")
        void deduplicatesCodes() {
            MetricBatchService.MetricBatch batch = service.batch(
                    List.of(MetricCode.MET_01, MetricCode.MET_01), MetricFilter.within(FROM, TO));

            assertThat(batch.metrics()).hasSize(1);
            assertThat(repository.queryCount()).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("单项失败隔离")
    class FailureIsolation {

        @Test
        @DisplayName("MET-03 取数失败：该项降级为不可计算并带原因，其余照常返回值")
        void oneFailureDoesNotBreakOthers() {
            repository.withFailure(MetricCode.MET_03);

            MetricBatchService.MetricBatch batch = service.batch(null, MetricFilter.within(FROM, TO));

            MetricValue broken = batch.metrics().get(MetricCode.MET_03);
            assertThat(broken.value()).isNull();
            assertThat(broken.reason()).contains("MET-03");
            assertThat(batch.metrics().get(MetricCode.MET_01).value()).isEqualTo(100.0);
            assertThat(batch.metrics().get(MetricCode.MET_10).value()).isEqualTo(34.7);
        }

        @Test
        @DisplayName("MET-06 某分类缺数时不整屏报错，只有它不可计算")
        void missingCategoryOnlyBreaksIndustryMetric() {
            InMemoryMetricQueryRepository partial = new InMemoryMetricQueryRepository()
                    .withPositions(new MetricCalculator.PositionCounts(10, 9, 8));
            MetricBatchService local = new MetricBatchService(partial);

            MetricBatchService.MetricBatch batch = local.batch(null, MetricFilter.within(FROM, TO));

            assertThat(batch.metrics().get(MetricCode.MET_06).value()).isNull();
            assertThat(batch.metrics().get(MetricCode.MET_06).reason()).isNotBlank();
            assertThat(batch.metrics().get(MetricCode.MET_01).value()).isEqualTo(10.0);
        }

        @Test
        @DisplayName("筛选条件为空直接拒绝 40001，不降级成空结果")
        void rejectsNullFilter() {
            assertThatThrownBy(() -> service.batch(null, null))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.PARAM_INVALID);
        }
    }

    /**
     * plan v0.68 / tasks 4.4.23：「全库口径」指标带维度切片时的行为。
     *
     * <p>MET-04 的「季度新增企业数」与 MET-10 的「数据质量」都不是按某个企业 / 岗位 / 技能
     * 聚合出来的：前者的取值是「全库企业主体本季度比上季度多了几家」，后者按导入批次统计
     * （`imp_row_result` 里根本没有企业 / 岗位 / 技能列）。带维度时沿用上一次取到的数字，
     * 就是拿陈旧值冒充筛选结果——与造 0 同罪（BI-12）。故显式置空并给原因。
     *
     * <p>MET-02「技能标签数」同理但原因不同：它统计的是标签词表（OI-14 的计数对象尚未裁决），
     * 与这批帖子没有关系，带维度给全库数会被读成「这家企业涉及 81 个标签」。
     */
    @Nested
    @DisplayName("全库口径指标按维度切片")
    class GlobalOnlyMetrics {

        private static MetricFilter slice(Long enterpriseId, Long positionId, Long tagId) {
            return new MetricFilter(FROM, TO, null, null, enterpriseId, positionId, tagId);
        }

        @Test
        @DisplayName("带企业筛选：MET-04 / MET-10 置空并给原因，MET-01 照常出数")
        void enterpriseSliceMakesGlobalMetricsUncomputable() {
            MetricBatchService.MetricBatch batch = service.batch(
                    List.of(MetricCode.MET_01, MetricCode.MET_04, MetricCode.MET_10),
                    slice(4L, null, null));

            assertThat(batch.metrics().get(MetricCode.MET_01).value()).isEqualTo(100.0);
            assertThat(batch.metrics().get(MetricCode.MET_04).value()).isNull();
            assertThat(batch.metrics().get(MetricCode.MET_04).reason()).contains("全库口径");
            assertThat(batch.metrics().get(MetricCode.MET_10).value()).isNull();
            assertThat(batch.metrics().get(MetricCode.MET_10).reason()).contains("全库口径");
        }

        @Test
        @DisplayName("MET-02 也置空：词表规模与这批帖子无关，理由不与「全库口径」混写")
        void skillTagCountIsUncomputableUnderSlice() {
            MetricValue value = service.batch(List.of(MetricCode.MET_02), slice(4L, null, null))
                    .metrics().get(MetricCode.MET_02);

            assertThat(value.value()).isNull();
            assertThat(value.reason()).contains("标签词表");
            // 理由会原样显示在业务界面上：不得出现文档编号 / 表名（tasks 4.4.22 的判据）
            assertThat(value.reason()).doesNotContain("OI-14").doesNotContain("skill_tag");
            // 理由必须说「计数对象待裁决」，不能照抄 MET-04 的「全库口径」——
            // 那会让人以为补一个视图就能算出来，而实际是要先定口径。
            assertThat(value.reason()).doesNotContain("季度新增企业数");
        }

        @Test
        @DisplayName("岗位 / 技能切片同样置空：取数没有按这两个维度聚合")
        void positionOrTagSliceAlsoUncomputable() {
            assertThat(service.batch(List.of(MetricCode.MET_04), slice(null, 6L, null))
                    .metrics().get(MetricCode.MET_04).value()).isNull();
            assertThat(service.batch(List.of(MetricCode.MET_10), slice(null, null, 39L))
                    .metrics().get(MetricCode.MET_10).value()).isNull();
        }

        @Test
        @DisplayName("不带维度时三项照常算：守卫不得把常态也判成不可计算")
        void noSliceKeepsThemComputable() {
            MetricBatchService.MetricBatch batch = service.batch(
                    List.of(MetricCode.MET_02, MetricCode.MET_04, MetricCode.MET_10),
                    MetricFilter.within(FROM, TO));

            assertThat(batch.metrics().get(MetricCode.MET_02).value()).isNotNull();
            assertThat(batch.metrics().get(MetricCode.MET_04).value()).isNotNull();
            assertThat(batch.metrics().get(MetricCode.MET_10).value()).isNotNull();
        }
    }
}
