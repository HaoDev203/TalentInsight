package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.metric.DeltaType;
import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MetricCode;
import com.njuit.ti.analysis.domain.metric.MetricValue;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.metric.PositionDetailRanker;
import com.njuit.ti.analysis.domain.metric.SkillHeatCalculator;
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
 * 单指标查询（tasks 3.3.1；SCN-03、REQ-10、AC-13）。
 *
 * <p>四条判据：
 * <ol>
 *   <li><b>五字段齐全</b>——{@code value/delta/deltaType/reason/calculatorVersion}；
 *       不可计算时 {@code value=null} 但 {@code reason} 非空（BI-12）；</li>
 *   <li><b>时间窗缺失即拒</b>——{@code 40001}，不默认全年（AC-13）；</li>
 *   <li><b>多维同时筛选取交集</b>——筛选条件原样透传到端口，服务层不得自行丢弃维度；</li>
 *   <li><b>排行类指标不走单值接口</b>——MET-07/MET-09 是列表，塞进 {@link MetricValue}
 *       只能编一个并不存在的「汇总值」，故显式拒绝并给出专用入口；</li>
 *   <li><b>取数失败降级而不报错</b>——仓储对「缺口径」的指标（MET-06 产业趋势）显式抛
 *       {@code UnsupportedOperationException}；单项端点必须与批量端点返回**逐字相同**的
 *       `value=null + reason`（BI-11）。此前单项少了这层 catch，同一指标在批量端点显示
 *       「不可计算」、在单项端点回 `50000 系统错误`（MET-06 实测，2026-12-10）。</li>
 * </ol>
 */
class MetricQueryServiceTest {

    private static final MonthPeriod FROM = MonthPeriod.of(2026, 7);
    private static final MonthPeriod TO = MonthPeriod.of(2026, 9);

    private InMemoryMetricQueryRepository repository;
    private MetricQueryService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryMetricQueryRepository();
        service = new MetricQueryService(repository);
    }

    @Nested
    @DisplayName("五字段齐全")
    class FieldCompleteness {

        @Test
        @DisplayName("MET-01 返回 value/delta/deltaType/reason/version，同比按 (本期−同期)/同期")
        void returnsAllFiveFields() {
            repository.withPositions(new MetricCalculator.PositionCounts(100, 80, 90));

            MetricValue value = service.query(MetricCode.MET_01, MetricFilter.within(FROM, TO));

            assertThat(value.value()).isEqualTo(100.0);
            assertThat(value.delta()).isEqualTo(25.0);
            assertThat(value.deltaType()).isEqualTo(DeltaType.YOY);
            assertThat(value.reason()).isNull();
            assertThat(value.calculatorVersion()).isNotBlank();
        }

        @Test
        @DisplayName("MET-03 无已判定样本：value 为 null 且 reason 非空，不落 0")
        void uncomputableCarriesReason() {
            repository.withAiRatios(new MetricCalculator.AiRatioCounts(0, 0, 12, 0, 0));

            MetricValue value = service.query(MetricCode.MET_03, MetricFilter.within(FROM, TO));

            assertThat(value.value()).isNull();
            assertThat(value.reason()).isNotBlank();
        }

        @Test
        @DisplayName("MET-04 的 delta 是绝对家数而非百分比（AC-57：季度新增 416）")
        void enterpriseDeltaIsAbsolute() {
            repository.withEnterprises(new MetricCalculator.EnterpriseCounts(28416, 28000));

            MetricValue value = service.query(MetricCode.MET_04, MetricFilter.within(FROM, TO));

            assertThat(value.value()).isEqualTo(28416.0);
            assertThat(value.delta()).isEqualTo(416.0);
        }
    }

    @Nested
    @DisplayName("时间窗必填")
    class TimeWindow {

        @Test
        @DisplayName("缺时间窗直接构造失败（40001），不默认全年")
        void rejectsMissingWindow() {
            assertThatThrownBy(() -> new MetricFilter(null, TO, null, null, null, null, null))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("时间窗必填");
        }

        @Test
        @DisplayName("起始月晚于结束月被拒")
        void rejectsReversedWindow() {
            assertThatThrownBy(() -> MetricFilter.within(TO, FROM))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("不能晚于");
        }

        @Test
        @DisplayName("筛选条件为空时服务直接拒绝，不静默查全量")
        void rejectsNullFilter() {
            assertThatThrownBy(() -> service.query(MetricCode.MET_01, null))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.PARAM_INVALID);
        }
    }

    @Nested
    @DisplayName("多维组合取交集")
    class DimensionIntersection {

        @Test
        @DisplayName("区域 + 岗位 + 时间三条件同时生效并原样透传")
        void passesAllDimensionsDown() {
            MetricFilter filter = new MetricFilter(FROM, TO, "江苏", "南京", 3L, 7L, 11L);

            service.query(MetricCode.MET_01, filter);

            assertThat(repository.lastFilter()).isEqualTo(filter);
        }

        @Test
        @DisplayName("MET-06 总量 = 三类之和，三类不串（AS-06 不设其他类）")
        void industryTotalSumsThreeCategories() {
            repository.withIndustry(PositionCategory.SOFTWARE,
                            new MetricCalculator.MonthlyIndustryCounts(100, 90))
                    .withIndustry(PositionCategory.DATA_AI,
                            new MetricCalculator.MonthlyIndustryCounts(50, 40))
                    .withIndustry(PositionCategory.TEST_OPS,
                            new MetricCalculator.MonthlyIndustryCounts(10, 10));

            MetricValue value = service.query(MetricCode.MET_06, MetricFilter.within(FROM, TO));

            assertThat(value.value()).isEqualTo(160.0);
            // (160 − 140) / 140 × 100 = 14.2857… → 14.29
            assertThat(value.delta()).isEqualTo(14.29);
        }
    }

    @Nested
    @DisplayName("取数失败降级，不抛 500")
    class FailureDegradesToUncomputable {

        @Test
        @DisplayName("MET-06 取数未接入：单项回 value=null + reason，而不是 50000 系统错误")
        void industryGapDegradesInsteadOfThrowing() {
            repository.withFailure(MetricCode.MET_06);

            MetricValue value = service.query(MetricCode.MET_06, MetricFilter.within(FROM, TO));

            assertThat(value.value()).isNull();
            assertThat(value.reason()).startsWith("MET-06 不可计算：");
        }

        @Test
        @DisplayName("同一指标两条入口的 reason 逐字相等（BI-11）")
        void singleAndBatchShareTheSameReason() {
            repository.withFailure(MetricCode.MET_06);
            MetricFilter filter = MetricFilter.within(FROM, TO);

            MetricValue single = service.query(MetricCode.MET_06, filter);
            MetricValue batched = new MetricBatchService(repository)
                    .batch(List.of(MetricCode.MET_06), filter)
                    .metrics().get(MetricCode.MET_06);

            assertThat(single.reason()).isEqualTo(batched.reason());
        }

        @Test
        @DisplayName("排行类指标仍抛 40001：那是调错端点，不是「算不出来」")
        void rankingStillRejectedWith40001() {
            assertThatThrownBy(() -> service.query(MetricCode.MET_07, MetricFilter.within(FROM, TO)))
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Nested
    @DisplayName("排行类指标")
    class RankingMetrics {

        @Test
        @DisplayName("MET-07 走单值接口被拒 40001：热度是列表，没有可展示的单一值")
        void rejectsSkillHeatAsSingleValue() {
            assertThatThrownBy(() -> service.query(MetricCode.MET_07, MetricFilter.within(FROM, TO)))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.PARAM_INVALID);
        }

        @Test
        @DisplayName("MET-07 由 skillHeat 返回带名次的热度列表")
        void skillHeatReturnsRankedList() {
            repository.withSkillMetrics(List.of(
                    new SkillHeatCalculator.SkillMetric("Java", 120, 3000, 20),
                    new SkillHeatCalculator.SkillMetric("Go", 60, 5000, 40)));

            SkillHeatCalculator.SkillHeatResult result = service.skillHeat(MetricFilter.within(FROM, TO));

            assertThat(result.items()).hasSize(2);
            assertThat(result.items().get(0).rank()).isEqualTo(1);
            assertThat(result.calculatorVersion()).isNotBlank();
        }

        @Test
        @DisplayName("MET-09 排行条数为 0 时拒绝，不下发全量")
        void rejectsNonPositiveTopN() {
            assertThatThrownBy(() -> service.positionRanking(MetricFilter.within(FROM, TO), 0))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.PARAM_INVALID);
        }

        @Test
        @DisplayName("MET-09 返回明细且不带紧缺字段（D-23）")
        void positionRankingHasNoShortageField() {
            repository.withPositionDetails(List.of(
                    new PositionDetailRanker.PositionDetail("Java 开发工程师", 120, 25.0, null,
                            List.of("Java", "Spring"), List.of("南京"))));

            List<PositionDetailRanker.PositionDetail> rows =
                    service.positionRanking(MetricFilter.within(FROM, TO), 10);

            assertThat(rows).hasSize(1);
            assertThat(rows.get(0).positionName()).isEqualTo("Java 开发工程师");
        }
    }
}
