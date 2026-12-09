package com.njuit.ti.analysis.infra.adapter;

import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.port.DemandTagSource;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.infra.mapper.AnalysisQueryMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 缺口方向支撑数回填（tasks 3.11.3；AC-33、BI-11、ai-prompts §6.5 第 3 条）。
 *
 * <p>这层测的是「参数怎么传、结果怎么取、错的情形怎么拒」，<b>不是 SQL 的去重行为</b>——
 * {@code COUNT(DISTINCT)} 是否真的把「一帖两标签」算成一次，只有连真库才验证得了；
 * 那部分证据记在 tasks 3.11.3 的完成记录里（真机 SQL 实测）。
 *
 * <p>之所以坚持分两层，是因为 2026-12-05 那次教训：{@code supportOf} 一直是 {@code throw}，
 * 而 3.11.1 的 Fake 端口一路绿灯——<b>单测全绿、真机一调用就炸</b>。
 * 这一层至少保证「真实调用了、参数对、0 不被当成异常」。
 */
class DemandTagSourceImplTest {

    private static final MetricFilter FILTER = new MetricFilter(
            MonthPeriod.of(2026, 1), MonthPeriod.of(2026, 6), null, null, null, null, null);

    private AnalysisQueryMapper mapper;
    private DemandTagSourceImpl source;

    @BeforeEach
    void setUp() {
        mapper = mock(AnalysisQueryMapper.class);
        source = new DemandTagSourceImpl(mapper, java.time.Clock.systemUTC());
    }

    private static Map<String, Object> row(long posts, long enterprises) {
        Map<String, Object> m = new HashMap<>();
        m.put("post_count", posts);
        m.put("enterprise_count", enterprises);
        return m;
    }

    @Test
    @DisplayName("正常回填：帖数与企业数分别透出")
    void returnsAggregatedCounts() {
        when(mapper.gapSupport(eq("2026-01"), eq("2026-06"), any(), any(), anyCollection()))
                .thenReturn(row(7, 3));

        DemandTagSource.TagSupport support = source.supportOf(List.of(21L, 22L), FILTER);

        assertThat(support.postCount()).isEqualTo(7);
        assertThat(support.enterpriseCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("查询参数透传：时间窗与筛选条件来自同一个 filter")
    void passesFilterThrough() {
        MetricFilter scoped = new MetricFilter(MonthPeriod.of(2026, 2), MonthPeriod.of(2026, 8),
                null, null, 99L, 77L, null);
        when(mapper.gapSupport(any(), any(), any(), any(), anyCollection())).thenReturn(row(1, 1));

        source.supportOf(List.of(5L), scoped);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<java.util.Collection<Long>> tags = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(mapper).gapSupport(eq("2026-02"), eq("2026-08"), eq(99L), eq(77L), tags.capture());
        assertThat(tags.getValue()).containsExactly(5L);
    }

    @Test
    @DisplayName("0 是真实值：范围内确实没有岗位，不得报错也不得当成不可计算")
    void zeroIsARealValue() {
        when(mapper.gapSupport(any(), any(), any(), any(), anyCollection())).thenReturn(row(0, 0));

        DemandTagSource.TagSupport support = source.supportOf(List.of(30L), FILTER);

        assertThat(support.postCount()).isZero();
        assertThat(support.enterpriseCount()).isZero();
    }

    @Test
    @DisplayName("空标签集合显式拒绝，且不查库")
    void emptyTagsIsRejected() {
        assertThatThrownBy(() -> source.supportOf(List.of(), FILTER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("至少需要一个标签");
        assertThatThrownBy(() -> source.supportOf(null, FILTER))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(mapper);
    }

    @Test
    @DisplayName("列标签大小写漂移仍能取到值：不把「查到了但 key 不符」当成 0")
    void toleratesColumnCaseDrift() {
        Map<String, Object> drifted = new HashMap<>();
        drifted.put("POST_COUNT", 4L);
        drifted.put("ENTERPRISE_COUNT", 2L);
        when(mapper.gapSupport(any(), any(), any(), any(), anyCollection())).thenReturn(drifted);

        DemandTagSource.TagSupport support = source.supportOf(List.of(1L), FILTER);

        assertThat(support.postCount()).isEqualTo(4);
        assertThat(support.enterpriseCount()).isEqualTo(2);
    }
}
