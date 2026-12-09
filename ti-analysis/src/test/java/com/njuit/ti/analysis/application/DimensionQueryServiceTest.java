package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.metric.PositionDetailRanker;
import com.njuit.ti.analysis.domain.repository.InMemoryMetricQueryRepository;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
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
 * 多维组合查询（tasks 3.3.5；SCN-03、REQ-10、AC-13、NFR-07）。
 *
 * <p>判据：
 * <ol>
 *   <li>五维（时间 / 省 / 市 / 企业 / 岗位 / 技能）任意组合，组合数覆盖 ≥4 组；</li>
 *   <li>维度以对象表达，服务层<b>不拼 SQL 字符串</b>——条件原样作为 {@link MetricFilter}
 *       传到端口，出现拼接就说明条件被拆成了字符串；</li>
 *   <li>执行计划断言（{@code type != ALL}）需连库，归 5.8 集成回归；本类只钉住
 *       「筛选条件完整下传」这一前提，避免 5.8 拿到一个已被丢维度的查询。</li>
 * </ol>
 */
class DimensionQueryServiceTest {

    private static final MonthPeriod FROM = MonthPeriod.of(2026, 7);
    private static final MonthPeriod TO = MonthPeriod.of(2026, 9);

    private InMemoryMetricQueryRepository repository;
    private DimensionQueryService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryMetricQueryRepository()
                .withPositions(new MetricCalculator.PositionCounts(120, 100, 110))
                .withPositionDetails(List.of(
                        new PositionDetailRanker.PositionDetail("Java 开发工程师", 60, 20.0, null,
                                List.of("Java"), List.of("南京", "苏州")),
                        new PositionDetailRanker.PositionDetail("数据分析师", 40, 10.0, null,
                                List.of("SQL"), List.of("南京"))));
        service = new DimensionQueryService(repository);
    }

    @Nested
    @DisplayName("五维任意组合")
    class Combinations {

        @Test
        @DisplayName("只按时间：生效维度只有时间，其余维度不限")
        void timeOnly() {
            DimensionQueryService.DimensionSummary summary =
                    service.summarize(MetricFilter.within(FROM, TO), 10);

            assertThat(summary.activeDimensions()).containsExactly("时间");
            assertThat(summary.positionCount().value()).isEqualTo(120.0);
            assertThat(summary.ranking()).hasSize(2);
        }

        @Test
        @DisplayName("时间 + 省：两个维度同时生效")
        void timeAndProvince() {
            MetricFilter filter = new MetricFilter(FROM, TO, "江苏", null, null, null, null);

            DimensionQueryService.DimensionSummary summary = service.summarize(filter, 10);

            assertThat(summary.activeDimensions()).containsExactly("时间", "区域");
            assertThat(repository.lastFilter()).isEqualTo(filter);
        }

        @Test
        @DisplayName("时间 + 省 + 市：区域仍是「一个维度」，但省市两级都下传")
        void provinceAndCityAreOneDimension() {
            MetricFilter filter = new MetricFilter(FROM, TO, "江苏", "南京", null, null, null);

            DimensionQueryService.DimensionSummary summary = service.summarize(filter, 10);

            assertThat(summary.activeDimensions()).containsExactly("时间", "区域");
            assertThat(repository.lastFilter().province()).isEqualTo("江苏");
            assertThat(repository.lastFilter().city()).isEqualTo("南京");
        }

        @Test
        @DisplayName("企业 + 岗位 + 技能 + 时间：四维交集全部下传")
        void fourDimensions() {
            MetricFilter filter = new MetricFilter(FROM, TO, null, null, 3L, 7L, 11L);

            DimensionQueryService.DimensionSummary summary = service.summarize(filter, 10);

            assertThat(summary.activeDimensions())
                    .containsExactly("时间", "企业", "岗位", "技能");
            assertThat(repository.lastFilter()).isEqualTo(filter);
        }

        @Test
        @DisplayName("五维全开：条件对象一个不减地传到端口（不做「多余维度忽略」）")
        void allFiveDimensions() {
            MetricFilter filter = new MetricFilter(FROM, TO, "江苏", "南京", 3L, 7L, 11L);

            service.summarize(filter, 10);

            assertThat(repository.lastFilter()).isEqualTo(filter);
        }
    }

    @Nested
    @DisplayName("入口守卫")
    class Guards {

        @Test
        @DisplayName("筛选条件为空 40001")
        void rejectsNullFilter() {
            assertThatThrownBy(() -> service.summarize(null, 10))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.PARAM_INVALID);
        }

        @Test
        @DisplayName("排行条数非正 40001")
        void rejectsNonPositiveTopN() {
            assertThatThrownBy(() -> service.summarize(MetricFilter.within(FROM, TO), 0))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.PARAM_INVALID);
        }
    }
}
