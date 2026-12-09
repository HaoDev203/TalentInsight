package com.njuit.ti.analysis.infra.adapter;

import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.port.CooccurrenceReader;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.infra.mapper.AnalysisQueryMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * 共现取数：时间窗真的下传、分子分母同一区间、越界不静默修正（tasks 6.8.7；AC-13/AC-58）。
 *
 * <p>这层测「参数怎么传、越界怎么拒」，<b>不测 SQL 的过滤效果</b>——`stat_month` 落在
 * `v_post_for_analysis` 上，join 是否真的把区间缩小只有连真库才验证得了（证据记在
 * tasks 6.8.7 完成记录里：同 tag 的 `2026 全年` 与 `2020 年 1-2 月` 结果必须不同）。
 *
 * <p><b>为什么专门断言「两条 SQL 收到同一个 from/to」</b>：支持度 = 分子 ÷ 分母。
 * 分母若退回全量，比值会大于 1，而旧实现用 {@code Math.min(1.0, …)} 把它压成 100%——
 * 页面显示得最正常、数字最错。用例把「同窗」和「不 clamp」两件事分别钉住。
 */
class CooccurrenceReaderImplTest {

    private static final MetricFilter FILTER = new MetricFilter(
            MonthPeriod.of(2026, 1), MonthPeriod.of(2026, 12), null, null, null, 77L, null);
    private static final String FROM = "2026-01";
    private static final String TO = "2026-12";

    private AnalysisQueryMapper mapper;
    private CooccurrenceReaderImpl reader;

    @BeforeEach
    void setUp() {
        mapper = mock(AnalysisQueryMapper.class);
        reader = new CooccurrenceReaderImpl(mapper);
    }

    private static Map<String, Object> row(long tagId, String name, long count) {
        Map<String, Object> row = new HashMap<>();
        row.put("tag_id", tagId);
        row.put("tag_name", name);
        row.put("co_count", count);
        return row;
    }

    @Test
    @DisplayName("时间窗与岗位条件同时下传给分子和分母（同一个 from/to）")
    void passesSameWindowToBothQueries() {
        when(mapper.postsWithTag(44L, FROM, TO, 77L)).thenReturn(10L);
        when(mapper.cooccurrence(44L, FROM, TO, 77L, 5))
                .thenReturn(List.of(row(21L, "MySQL", 4L)));

        List<CooccurrenceReader.Cooccurrence> rows = reader.topFor(44L, FILTER, 5);

        verify(mapper).postsWithTag(44L, FROM, TO, 77L);
        verify(mapper).cooccurrence(44L, FROM, TO, 77L, 5);
        verifyNoMoreInteractions(mapper);
        assertThat(rows).singleElement()
                .satisfies(r -> {
                    assertThat(r.tagId()).isEqualTo(21L);
                    assertThat(r.name()).isEqualTo("MySQL");
                    assertThat(r.count()).isEqualTo(4);
                    assertThat(r.support()).isEqualTo(0.4);
                });
    }

    @Test
    @DisplayName("分母 0 → 空列表且不再查分子（0 是结论，不是 0% 支持度）")
    void zeroDenominatorSkipsNumerator() {
        when(mapper.postsWithTag(44L, FROM, TO, 77L)).thenReturn(0L);

        assertThat(reader.topFor(44L, FILTER, 10)).isEmpty();
        verify(mapper, org.mockito.Mockito.never())
                .cooccurrence(anyLong(), eq(FROM), eq(TO), eq(77L), anyInt());
    }

    @Test
    @DisplayName("分子大于分母 → 抛异常，不用 min(1.0) 压成 100%")
    void inconsistentRatioFailsLoudly() {
        when(mapper.postsWithTag(44L, FROM, TO, 77L)).thenReturn(10L);
        when(mapper.cooccurrence(44L, FROM, TO, 77L, 10))
                .thenReturn(List.of(row(21L, "MySQL", 12L)));

        assertThatThrownBy(() -> reader.topFor(44L, FILTER, 10))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("分子分母口径不一致");
    }

    @Test
    @DisplayName("支持度恰好 1.0 是合法值，不触发越界判定")
    void fullSupportIsLegal() {
        when(mapper.postsWithTag(44L, FROM, TO, 77L)).thenReturn(10L);
        when(mapper.cooccurrence(44L, FROM, TO, 77L, 10))
                .thenReturn(List.of(row(21L, "MySQL", 10L)));

        assertThat(reader.topFor(44L, FILTER, 10)).singleElement()
                .satisfies(r -> assertThat(r.support()).isEqualTo(1.0));
    }

    @Test
    @DisplayName("筛选条件缺失、Top N 非正都在取数前拒绝")
    void rejectsBadArgsBeforeQuerying() {
        assertThatThrownBy(() -> reader.topFor(44L, null, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("时间窗必填");
        assertThatThrownBy(() -> reader.topFor(44L, FILTER, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Top N 必须为正");
        verifyNoMoreInteractions(mapper);
    }
}
