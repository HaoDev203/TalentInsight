package com.njuit.ti.analysis.domain.repository;

import com.njuit.ti.analysis.domain.MonthlyDemand;
import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.enums.HeadcountState;
import com.njuit.ti.common.enums.PositionCategory;
import com.njuit.ti.common.enums.ValidityState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.5.2：分析域内存替身与端口入参的契约。
 *
 * <p>三处要点：
 * <ol>
 *   <li>{@link MetricFilter} **构造不出「没有时间窗」的实例**——AC-13 与 3.3.1 都要求
 *       缺省时间窗必须拒绝，这条约束放在类型上比放在每个 service 里可靠；</li>
 *   <li>`replaceMonth` 是**整体替换**，同一批数据跑两次结果不变（3.3.16 幂等），
 *       且不会把别的月份一起清掉（3.3.15 的「单月失败不影响其他月份」）；</li>
 *   <li>取数替身只回放预置的「口径输入」，不实现筛选——SQL 的正确性归 Phase 5，
 *       在内存里抄一遍 SQL 只会让两边一起错。</li>
 * </ol>
 */
@DisplayName("2.5.2 分析域内存替身（时间窗 · 幂等替换 · 口径输入）")
class InMemoryRepositoryContractTest {

    private static final MonthPeriod SEP = MonthPeriod.of(2026, 9);
    private static final MonthPeriod OCT = MonthPeriod.of(2026, 10);

    @Nested
    @DisplayName("MetricFilter")
    class Filters {

        @Test
        @DisplayName("时间窗缺失直接拒（不许退化成全量查询）")
        void timeWindowRequired() {
            assertThatThrownBy(() -> new MetricFilter(null, OCT, null, null, null, null, null))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("时间窗必填");
            assertThatThrownBy(() -> MetricFilter.within(SEP, null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("起始月晚于结束月拒（区间反了通常是把参数顺序写错）")
        void reversedRangeRejected() {
            assertThatThrownBy(() -> MetricFilter.within(OCT, SEP))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("起始月不能晚于结束月");
        }

        @Test
        @DisplayName("空白维度归一为 null（不限），不是空串参与筛选")
        void blankDimensionIsUnlimited() {
            MetricFilter filter = new MetricFilter(SEP, OCT, "  ", " 南京 ", null, null, null);

            assertThat(filter.province()).isNull();
            assertThat(filter.city()).isEqualTo("南京");
        }

        @Test
        @DisplayName("id 维度必须为正：0 与负数都是编程错误")
        void idsMustBePositive() {
            assertThatThrownBy(() -> new MetricFilter(SEP, OCT, null, null, 0L, null, null))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("MonthlyDemandRepository")
    class MonthlyDemands {

        @Test
        @DisplayName("整体替换：同批数据跑两次，行数不变（重算幂等）")
        void replaceIsIdempotent() {
            InMemoryMonthlyDemandRepository repository = new InMemoryMonthlyDemandRepository();

            repository.replaceMonth(SEP, List.of(demand(1L, 100L, 3)));
            repository.replaceMonth(SEP, List.of(demand(1L, 100L, 3)));

            assertThat(repository.findByMonth(SEP)).hasSize(1);
        }

        @Test
        @DisplayName("替换只影响目标月份，其他月份原样保留")
        void replaceOnlyTouchesGivenMonth() {
            InMemoryMonthlyDemandRepository repository = new InMemoryMonthlyDemandRepository();
            repository.replaceMonth(SEP, List.of(demand(1L, 100L, 3)));
            repository.replaceMonth(OCT, List.of(demandOf(OCT, 1L, 100L, 5)));

            repository.replaceMonth(OCT, List.of());

            assertThat(repository.findByMonth(OCT)).isEmpty();
            assertThat(repository.findByMonth(SEP)).hasSize(1);
        }

        @Test
        @DisplayName("批内同企业同岗位出现两行 → 拒（UK-21，说明 GROUP BY 漏维度）")
        void duplicateKeyInBatchRejected() {
            InMemoryMonthlyDemandRepository repository = new InMemoryMonthlyDemandRepository();

            assertThatThrownBy(() -> repository.replaceMonth(SEP,
                    List.of(demand(1L, 100L, 3), demand(1L, 100L, 4))))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("UK-21");
        }

        @Test
        @DisplayName("批次内混入别的月份 → 拒（调用方把月份切错了）")
        void foreignMonthRejected() {
            InMemoryMonthlyDemandRepository repository = new InMemoryMonthlyDemandRepository();

            assertThatThrownBy(() -> repository.replaceMonth(SEP, List.of(demandOf(OCT))))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("MetricQueryRepository")
    class MetricQueries {

        @Test
        @DisplayName("默认零值：无数据与 0 值在替身上是同一个零，区别由指标层表达")
        void defaultsAreEmpty() {
            InMemoryMetricQueryRepository repository = new InMemoryMetricQueryRepository();

            assertThat(repository.countPositions(MetricFilter.within(SEP, OCT)).current()).isZero();
            assertThat(repository.countByCity(MetricFilter.within(SEP, OCT))).isEmpty();
        }

        @Test
        @DisplayName("口径输入原样透传，筛选条件被记录（供次数与透传断言）")
        void passesFilterThrough() {
            InMemoryMetricQueryRepository repository = new InMemoryMetricQueryRepository()
                    .withPositions(new MetricCalculator.PositionCounts(128640, 120000, 124000))
                    .withTracks(new MetricCalculator.TrackCounts(Map.of(), 0, 0));
            MetricFilter filter = MetricFilter.within(SEP, OCT);

            MetricCalculator.PositionCounts counts = repository.countPositions(filter);

            assertThat(counts.current()).isEqualTo(128640);
            assertThat(repository.lastFilter()).isEqualTo(filter);
            assertThat(repository.queryCount()).isEqualTo(1);
        }

        @Test
        @DisplayName("未配置的产业分类是显式失败，不是返回 0（返回 0 会被当成真实趋势）")
        void missingIndustryConfigFailsLoudly() {
            InMemoryMetricQueryRepository repository = new InMemoryMetricQueryRepository();

            assertThatThrownBy(() -> repository.countIndustryMonth(
                    MetricFilter.within(SEP, OCT), PositionCategory.DATA_AI))
                    .isInstanceOf(IllegalStateException.class);
        }

        @Test
        @DisplayName("排行按 topN 截断，且 N 必须为正")
        void detailsRespectTopN() {
            InMemoryMetricQueryRepository repository = new InMemoryMetricQueryRepository()
                    .withPositionDetails(List.of(detail("Java开发工程师"), detail("前端开发工程师")));
            MetricFilter filter = MetricFilter.within(SEP, OCT);

            assertThat(repository.loadPositionDetails(filter, 1)).hasSize(1);
            assertThatThrownBy(() -> repository.loadPositionDetails(filter, 0))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("分布数据默认全空：薪资缺失计数为 0 而不是「有 0 个样本」的不可计算")
        void distributionDefaultsToEmpty() {
            InMemoryMetricQueryRepository repository = new InMemoryMetricQueryRepository();

            MetricQueryRepository.DistributionData data = repository.loadDistribution(
                    MetricFilter.within(SEP, OCT));

            assertThat(data.monthlySalaries()).isEmpty();
            assertThat(data.education()).isEmpty();
            assertThat(data.experience()).isEmpty();
            assertThat(data.missingSalaryCount()).isZero();
        }

        @Test
        @DisplayName("分布数据原样透传：未标注与不限是两个键，替身不合并")
        void distributionKeepsUnmarkedSeparate() {
            InMemoryMetricQueryRepository repository = new InMemoryMetricQueryRepository()
                    .withDistribution(new MetricQueryRepository.DistributionData(
                            List.of(20_000),
                            Map.of(EducationLevel.UNLIMITED, 5L, EducationLevel.UNMARKED, 3L),
                            Map.of(ExperienceLevel.UNMARKED, 2L), 1L));

            MetricQueryRepository.DistributionData data = repository.loadDistribution(
                    MetricFilter.within(SEP, OCT));

            assertThat(data.education()).containsEntry(EducationLevel.UNLIMITED, 5L)
                    .containsEntry(EducationLevel.UNMARKED, 3L);
            assertThat(data.missingSalaryCount()).isEqualTo(1);
        }
    }

    // ---------------------------------------------------------------- fixtures

    private static MonthlyDemand demand(long enterpriseId, long stdPositionId, int validPosts) {
        return demandOf(SEP, enterpriseId, stdPositionId, validPosts);
    }

    private static MonthlyDemand demandOf(MonthPeriod month) {
        return demandOf(month, 1L, 100L, 3);
    }

    private static MonthlyDemand demandOf(MonthPeriod month, long enterpriseId, long stdPositionId,
                                          int validPosts) {
        return new MonthlyDemand(null, enterpriseId, stdPositionId, month, validPosts,
                HeadcountState.CALCULATED, validPosts, ValidityState.VALID, "BATCH-1",
                LocalDateTime.of(2026, 11, 30, 2, 0));
    }

    private static com.njuit.ti.analysis.domain.metric.PositionDetailRanker.PositionDetail detail(String name) {
        return new com.njuit.ti.analysis.domain.metric.PositionDetailRanker.PositionDetail(
                name, 10, 5.0, null, List.of("Java"), List.of("南京"));
    }
}
