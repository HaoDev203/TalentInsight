package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.MonthlyDemand;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.repository.InMemoryMonthlyDemandRepository;
import com.njuit.ti.analysis.domain.repository.InMemoryMonthlyDemandSource;
import com.njuit.ti.analysis.domain.repository.MonthlyDemandSource;
import com.njuit.ti.common.enums.HeadcountState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 月度需求物化（tasks 3.3.15；SCN-03、REQ-10、spec B.5、BI-03/BI-04、TR-07）。
 *
 * <p>判据：
 * <ol>
 *   <li><b>与视图聚合逐条一致</b>——比行数**和每行人数**，不只比总数（总数相等而明细错位是常见错法）；</li>
 *   <li><b>未归一职位不生成记录</b>（BI-04）：{@code std_position_id} 为空的行必须被跳过；</li>
 *   <li><b>全部帖未标人数记「不可计算」不记 0</b>（DC-07、{@code ck_mth_22}）；</li>
 *   <li><b>单月失败不影响其他月份</b>（TR-07）：逐月独立事务，失败只标记该月；</li>
 *   <li><b>同月重跑幂等</b>：先删后插在同一事务内（由仓储的 {@code replaceMonth} 保证）。</li>
 * </ol>
 */
class MonthlyDemandRebuildServiceTest {

    private static final MonthPeriod AUG = MonthPeriod.of(2026, 8);
    private static final MonthPeriod SEP = MonthPeriod.of(2026, 9);

    private InMemoryMonthlyDemandSource source;
    private InMemoryMonthlyDemandRepository repository;
    private MonthlyDemandRebuildService service;

    @BeforeEach
    void setUp() {
        source = new InMemoryMonthlyDemandSource();
        repository = new InMemoryMonthlyDemandRepository();
        service = new MonthlyDemandRebuildService(source, repository);
    }

    private static MonthlyDemandSource.AggregatedDemand row(long enterpriseId, Long positionId,
                                                            Integer headcount, int posts) {
        return new MonthlyDemandSource.AggregatedDemand(enterpriseId, positionId, headcount, posts);
    }

    @Nested
    @DisplayName("逐条一致")
    class Materialization {

        @Test
        @DisplayName("行数与每行人数都与聚合结果一致")
        void rowsMatchAggregate() {
            source.withMonth(AUG, List.of(
                    row(1, 100L, 5, 3),
                    row(2, 100L, 2, 1),
                    row(1, 200L, 7, 4)));

            service.rebuild(List.of(AUG));

            List<MonthlyDemand> saved = repository.findByMonth(AUG);
            assertThat(saved).hasSize(3);
            assertThat(saved).extracting(MonthlyDemand::enterpriseId)
                    .containsExactlyInAnyOrder(1L, 2L, 1L);
            assertThat(saved).filteredOn(d -> d.enterpriseId() == 1L && d.stdPositionId() == 100L)
                    .singleElement()
                    .extracting(MonthlyDemand::headcount, MonthlyDemand::validPostCount)
                    .containsExactly(5, 3);
        }

        @Test
        @DisplayName("未归一职位（std_position_id 为空）不生成记录（BI-04）")
        void skipsUnnormalizedPositions() {
            source.withMonth(AUG, List.of(row(1, null, 5, 2), row(1, 100L, 3, 1)));

            MonthlyDemandRebuildService.RebuildResult result = service.rebuild(List.of(AUG));

            assertThat(repository.findByMonth(AUG)).hasSize(1);
            assertThat(result.months().get(0).skipped()).isEqualTo(1);
        }

        @Test
        @DisplayName("全部帖未标人数 → 不可计算且人数为 null，不是 0")
        void allMissingHeadcountIsNotComputable() {
            source.withMonth(AUG, List.of(row(1, 100L, null, 2)));

            service.rebuild(List.of(AUG));

            MonthlyDemand demand = repository.findByMonth(AUG).get(0);
            assertThat(demand.headcount()).isNull();
            assertThat(demand.headcountState()).isEqualTo(HeadcountState.NOT_COMPUTABLE);
        }
    }

    @Nested
    @DisplayName("按月独立")
    class PerMonthIsolation {

        @Test
        @DisplayName("某月失败只标记该月，其余月份照常写入")
        void singleMonthFailureDoesNotRollBackOthers() {
            source.withMonth(AUG, List.of(row(1, 100L, 5, 2)))
                    .withMonth(SEP, List.of(row(1, 100L, 3, 1)))
                    .failOn(SEP);

            MonthlyDemandRebuildService.RebuildResult result = service.rebuild(List.of(AUG, SEP));

            assertThat(result.months()).hasSize(2);
            assertThat(result.months().get(0).success()).isTrue();
            assertThat(result.months().get(1).success()).isFalse();
            assertThat(result.months().get(1).reason()).contains("2026-09");
            assertThat(repository.findByMonth(AUG)).hasSize(1);
            assertThat(repository.findByMonth(SEP)).isEmpty();
            assertThat(result.allSucceeded()).isFalse();
        }

        @Test
        @DisplayName("同月重跑幂等：行数不变、人数不变")
        void rerunIsIdempotent() {
            source.withMonth(AUG, List.of(row(1, 100L, 5, 3), row(2, 100L, 2, 1)));

            service.rebuild(List.of(AUG));
            service.rebuild(List.of(AUG));

            assertThat(repository.findByMonth(AUG)).hasSize(2);
            assertThat(repository.findByMonth(AUG))
                    .extracting(MonthlyDemand::headcount)
                    .containsExactlyInAnyOrder(5, 2);
        }

        @Test
        @DisplayName("该月确无数据时清空该月，而不是保留旧值")
        void emptyMonthClearsOldRows() {
            source.withMonth(AUG, List.of(row(1, 100L, 5, 3)));
            service.rebuild(List.of(AUG));

            source.withMonth(AUG, List.of());
            service.rebuild(List.of(AUG));

            assertThat(repository.findByMonth(AUG)).isEmpty();
        }

        @Test
        @DisplayName("月份列表为空时什么都不做，不报错")
        void emptyMonthListIsNoOp() {
            MonthlyDemandRebuildService.RebuildResult result = service.rebuild(List.of());

            assertThat(result.months()).isEmpty();
            assertThat(result.allSucceeded()).isTrue();
        }
    }
}
