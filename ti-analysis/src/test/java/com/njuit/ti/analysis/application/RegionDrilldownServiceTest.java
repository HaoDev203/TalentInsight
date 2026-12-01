package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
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
 * 省级下钻到市（tasks 3.3.7；SCN-03、REQ-11、AC-14）。
 *
 * <p>三条判据：
 * <ol>
 *   <li><b>各市之和 = 省级值</b>；不相等时**显式告警**，不静默取整、不把差额摊到某个市
 *       （AC-14 的「各市合计与省级一致」是要求，不是可选项——不一致说明两条查询口径不同，
 *       摊派只会把问题藏起来）；</li>
 *   <li><b>直辖市按省级单节点</b>：上海没有下级市，下钻只有一层，不伪造「上海市」下的分区；</li>
 *   <li>必须带省份：全省不做「省的下钻」，那等于没筛区域。</li>
 * </ol>
 */
class RegionDrilldownServiceTest {

    private static final MonthPeriod FROM = MonthPeriod.of(2026, 7);
    private static final MonthPeriod TO = MonthPeriod.of(2026, 9);

    private InMemoryMetricQueryRepository repository;
    private RegionDrilldownService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryMetricQueryRepository();
        service = new RegionDrilldownService(repository);
    }

    private static MetricFilter jiangsu() {
        return new MetricFilter(FROM, TO, "江苏", null, null, null, null);
    }

    @Nested
    @DisplayName("合计一致")
    class Consistent {

        @Test
        @DisplayName("各市之和等于省级值时不告警，且城市值原样返回")
        void noWarningWhenSumMatches() {
            repository.withPositions(new MetricCalculator.PositionCounts(39, 30, 35))
                    .withCityCounts(List.of(
                            new MetricCalculator.CityCount("南京", 27),
                            new MetricCalculator.CityCount("苏州", 12)));

            RegionDrilldownService.RegionDrilldown drilldown = service.drilldown(jiangsu());

            assertThat(drilldown.provinceTotal()).isEqualTo(39);
            assertThat(drilldown.cities()).hasSize(2);
            assertThat(drilldown.warnings()).isEmpty();
            assertThat(drilldown.singleNode()).isFalse();
        }

        @Test
        @DisplayName("省级为 0 且无城市：无数据不等于不一致，不告警")
        void zeroWithoutCitiesIsNotMismatch() {
            RegionDrilldownService.RegionDrilldown drilldown = service.drilldown(jiangsu());

            assertThat(drilldown.provinceTotal()).isZero();
            assertThat(drilldown.cities()).isEmpty();
            assertThat(drilldown.warnings()).isEmpty();
        }
    }

    @Nested
    @DisplayName("合计不一致")
    class Inconsistent {

        @Test
        @DisplayName("各市之和 39 ≠ 省级 40：给出可展示的告警项")
        void mismatchProducesWarning() {
            repository.withPositions(new MetricCalculator.PositionCounts(40, 30, 35))
                    .withCityCounts(List.of(
                            new MetricCalculator.CityCount("南京", 27),
                            new MetricCalculator.CityCount("苏州", 12)));

            RegionDrilldownService.RegionDrilldown drilldown = service.drilldown(jiangsu());

            assertThat(drilldown.warnings()).hasSize(1);
            assertThat(drilldown.warnings().get(0))
                    .contains("39")
                    .contains("40");
        }

        @Test
        @DisplayName("差额不摊到任何城市：城市值保持原样（不做事后调整）")
        void doesNotSpreadDifference() {
            repository.withPositions(new MetricCalculator.PositionCounts(40, 30, 35))
                    .withCityCounts(List.of(
                            new MetricCalculator.CityCount("南京", 27),
                            new MetricCalculator.CityCount("苏州", 12)));

            RegionDrilldownService.RegionDrilldown drilldown = service.drilldown(jiangsu());

            assertThat(drilldown.cities())
                    .extracting(MetricCalculator.CityCount::count)
                    .containsExactly(27L, 12L);
        }
    }

    @Nested
    @DisplayName("直辖市")
    class Municipality {

        @Test
        @DisplayName("上海下钻只有一层：单节点，不伪造下级分区")
        void shanghaiIsSingleNode() {
            repository.withPositions(new MetricCalculator.PositionCounts(27, 20, 25))
                    .withCityCounts(List.of(new MetricCalculator.CityCount("上海", 27)));

            RegionDrilldownService.RegionDrilldown drilldown = service.drilldown(
                    new MetricFilter(FROM, TO, "上海", null, null, null, null));

            assertThat(drilldown.singleNode()).isTrue();
            assertThat(drilldown.cities()).hasSize(1);
            assertThat(drilldown.cities().get(0).city()).isEqualTo("上海");
            assertThat(drilldown.warnings()).isEmpty();
        }
    }

    @Nested
    @DisplayName("入口守卫")
    class Guards {

        @Test
        @DisplayName("未指定省份时拒绝：全省不是「区域下钻」")
        void requiresProvince() {
            assertThatThrownBy(() -> service.drilldown(MetricFilter.within(FROM, TO)))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.PARAM_INVALID);
        }

        @Test
        @DisplayName("筛选条件为空 40001")
        void rejectsNullFilter() {
            assertThatThrownBy(() -> service.drilldown(null))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.PARAM_INVALID);
        }
    }
}
