package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.metric.TimeGranularity;
import com.njuit.ti.analysis.domain.repository.InMemoryMetricQueryRepository;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 趋势序列（tasks 3.3.11；SCN-03、REQ-13、AC-16/17/56、BI-11）。
 *
 * <p>判据：
 * <ol>
 *   <li><b>季度按天、年度按月</b>——粒度决定点数，不是决定聚合方式；</li>
 *   <li><b>无匹配数据时给提示，不填 0</b>（AC-17）：{@code points} 为空数组 + 文案；
 *       若返回 92 个 0，界面会画出一条贴底的折线，用户以为「这段时间没人招人」；</li>
 *   <li><b>「无数据」与「0 值」不混同</b>（3.3.12 判据）：区间内有数据的月份，
 *       即使当月为 0 也照常出点——那是真实的 0；</li>
 *   <li><b>三处同值</b>（AC-56）：序列求和等于同一筛选条件下的汇总值。</li>
 * </ol>
 */
class TrendSeriesServiceTest {

    private InMemoryMetricQueryRepository repository;
    private TrendSeriesService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryMetricQueryRepository();
        service = new TrendSeriesService(repository);
    }

    @Nested
    @DisplayName("粒度与点数")
    class Granularity {

        @Test
        @DisplayName("年度粒度按 12 个月出点，标签为 YYYY-MM")
        void yearlyHasTwelveMonthlyPoints() {
            repository.withPositionsFor(MonthPeriod.of(2026, 1),
                            new MetricCalculator.PositionCounts(10, 0, 0))
                    .withPositionsFor(MonthPeriod.of(2026, 7),
                            new MetricCalculator.PositionCounts(30, 0, 0))
                    .withPositions(new MetricCalculator.PositionCounts(40, 0, 0));

            TrendSeriesService.TrendSeries series = service.series(
                    MetricFilter.within(MonthPeriod.of(2026, 1), MonthPeriod.of(2026, 12)),
                    MonthPeriod.of(2026, 7), TimeGranularity.YEAR);

            assertThat(series.points()).hasSize(12);
            assertThat(series.points().get(0).label()).isEqualTo("2026-01");
            assertThat(series.points().get(0).value()).isEqualTo(10.0);
            assertThat(series.points().get(11).label()).isEqualTo("2026-12");
            assertThat(series.message()).isNull();
        }

        @Test
        @DisplayName("季度粒度按天出点：2026 Q3 共 31+31+30 = 92 个点")
        void quarterHasDailyPoints() {
            repository.withDayCount(LocalDate.of(2026, 7, 1), 3)
                    .withDayCount(LocalDate.of(2026, 9, 30), 5);

            TrendSeriesService.TrendSeries series = service.series(
                    MetricFilter.within(MonthPeriod.of(2026, 7), MonthPeriod.of(2026, 9)),
                    MonthPeriod.of(2026, 8), TimeGranularity.QUARTER);

            assertThat(series.points()).hasSize(92);
            assertThat(series.points().get(0).label()).isEqualTo("2026-07-01");
            assertThat(series.points().get(0).value()).isEqualTo(3.0);
            assertThat(series.points().get(91).label()).isEqualTo("2026-09-30");
            assertThat(series.points().get(91).value()).isEqualTo(5.0);
        }
    }

    @Nested
    @DisplayName("无数据 vs 0 值")
    class EmptyVersusZero {

        @Test
        @DisplayName("全区间无匹配：返回空数组 + 提示，不是一屏 0")
        void noMatchReturnsEmptyWithMessage() {
            TrendSeriesService.TrendSeries series = service.series(
                    MetricFilter.within(MonthPeriod.of(2026, 1), MonthPeriod.of(2026, 12)),
                    MonthPeriod.of(2026, 7), TimeGranularity.YEAR);

            assertThat(series.points()).isEmpty();
            assertThat(series.message()).isEqualTo("无符合条件数据");
        }

        @Test
        @DisplayName("区间内有数据时，个别月份为 0 仍是真实 0：照常出点")
        void zeroMonthIsStillAPoint() {
            repository.withPositionsFor(MonthPeriod.of(2026, 3),
                            new MetricCalculator.PositionCounts(5, 0, 0))
                    .withPositions(new MetricCalculator.PositionCounts(5, 0, 0));

            TrendSeriesService.TrendSeries series = service.series(
                    MetricFilter.within(MonthPeriod.of(2026, 1), MonthPeriod.of(2026, 12)),
                    MonthPeriod.of(2026, 7), TimeGranularity.YEAR);

            assertThat(series.points()).hasSize(12);
            assertThat(series.points().get(1).value()).isZero();
            assertThat(series.message()).isNull();
        }
    }

    @Nested
    @DisplayName("三处同值（AC-56）")
    class Consistency {

        @Test
        @DisplayName("序列求和 = 同一筛选条件下的汇总值")
        void seriesSumEqualsAggregate() {
            repository.withPositionsFor(MonthPeriod.of(2026, 1),
                            new MetricCalculator.PositionCounts(10, 0, 0))
                    .withPositionsFor(MonthPeriod.of(2026, 2),
                            new MetricCalculator.PositionCounts(20, 0, 0))
                    .withPositions(new MetricCalculator.PositionCounts(30, 0, 0));
            MetricFilter filter = MetricFilter.within(
                    MonthPeriod.of(2026, 1), MonthPeriod.of(2026, 12));

            TrendSeriesService.TrendSeries series =
                    service.series(filter, MonthPeriod.of(2026, 7), TimeGranularity.YEAR);

            double sum = series.points().stream()
                    .filter(p -> p.value() != null)
                    .mapToDouble(TrendSeriesService.TrendPoint::value)
                    .sum();
            assertThat(sum).isEqualTo(repository.countPositions(filter).current());
        }
    }

    @Nested
    @DisplayName("入口守卫")
    class Guards {

        @Test
        @DisplayName("筛选条件为空 40001")
        void rejectsNullFilter() {
            assertThatThrownBy(() -> service.series(null, MonthPeriod.of(2026, 7),
                    TimeGranularity.YEAR))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.PARAM_INVALID);
        }

        @Test
        @DisplayName("锚点或粒度为空 40001")
        void rejectsNullAnchorOrGranularity() {
            assertThatThrownBy(() -> service.series(
                    MetricFilter.within(MonthPeriod.of(2026, 1), MonthPeriod.of(2026, 12)),
                    null, TimeGranularity.YEAR))
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> service.series(
                    MetricFilter.within(MonthPeriod.of(2026, 1), MonthPeriod.of(2026, 12)),
                    MonthPeriod.of(2026, 7), null))
                    .isInstanceOf(BusinessException.class);
        }
    }
}
