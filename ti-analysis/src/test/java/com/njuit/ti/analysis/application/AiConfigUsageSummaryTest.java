package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.interfaces.dto.AiUsageVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;

import java.sql.Date;
import java.sql.ResultSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * tasks 4.4.19 / AC-71：用量汇总的 {@code hasData} 与三组 SQL 的落值（2026-12-05 补）。
 *
 * <p><b>这组用例是变异验证逼出来的。</b>先把 {@code totals.calls() > 0} 改成 {@code >= 0}
 * （即「永远有数据」），原有 2 条用例仍全绿——因为它们只测 {@code normalize} 的边界，
 * 而 {@code summary()} 的主体（三条 SQL + hasData）没有任何一条用例经过。
 * 这正是「单测绿但实现是 throw」的同一类问题：测了装配，没测行为。
 *
 * <p><b>{@code hasData} 为什么要单独断言。</b>它是「查过但没数据」与「有数据」的唯一区分。
 * 恒真会让页面在真正零调用时显示一组 0，管理员据此以为「模型跑过但没消耗」，
 * 于是去查计费而不是查「为什么一次都没调」——BI-12 说的就是这个坑。
 */
@DisplayName("4.4.19 用量汇总 hasData 与落值（AC-71、BI-12）")
class AiConfigUsageSummaryTest {

    /** 造一条汇总行（列名与 SQL 别名一致，RowMapper 按别名取值）。 */
    private static ResultSet totalsRow(long calls, long total, long prompt,
                                       long completion, long failed, long withoutTokens) {
        ResultSet rs = mock(ResultSet.class);
        try {
            when(rs.getLong("calls")).thenReturn(calls);
            when(rs.getLong("total_tokens")).thenReturn(total);
            when(rs.getLong("prompt_tokens")).thenReturn(prompt);
            when(rs.getLong("completion_tokens")).thenReturn(completion);
            when(rs.getLong("failed")).thenReturn(failed);
            when(rs.getLong("without_tokens")).thenReturn(withoutTokens);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return rs;
    }

    @SuppressWarnings("unchecked")
    private static AiConfigQueryService serviceWith(ResultSet totals,
                                                    List<AiUsageVO.SceneUsage> scenes,
                                                    List<AiUsageVO.DayUsage> days) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        // 第一条：totals —— queryForObject(sql, RowMapper, from)
        when(jdbc.queryForObject(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenAnswer(inv -> ((RowMapper<?>) inv.getArgument(1))
                        .mapRow(totals, 0));

        // 后两条：byScene / byDay —— query(sql, RowCallbackHandler, from)
        // 注意：JdbcTemplate.query(...) 返回 void，不能用 when(...) 打桩，必须 doAnswer
        doAnswer(inv -> {
                    RowCallbackHandler handler = inv.getArgument(1);
                    String sql = inv.getArgument(0);
                    if (sql.contains("GROUP BY scene")) {
                        ResultSet rs = mock(ResultSet.class);
                        for (AiUsageVO.SceneUsage s : scenes) {
                            when(rs.getString("scene")).thenReturn(s.scene());
                            when(rs.getLong("calls")).thenReturn(s.calls());
                            when(rs.getLong("tokens")).thenReturn(s.tokens());
                            when(rs.getLong("failed")).thenReturn(s.failed());
                            handler.processRow(rs);
                        }
                    } else if (sql.contains("GROUP BY DATE")) {
                        ResultSet rs = mock(ResultSet.class);
                        for (AiUsageVO.DayUsage d : days) {
                            when(rs.getDate("day")).thenReturn(Date.valueOf(d.day()));
                            when(rs.getLong("calls")).thenReturn(d.calls());
                            when(rs.getLong("tokens")).thenReturn(d.tokens());
                            handler.processRow(rs);
                        }
                    }
                    return null;
                })
                .when(jdbc).query(anyString(), any(RowCallbackHandler.class), any(Object[].class));

        return new AiConfigQueryService(jdbc);
    }

    @Test
    @DisplayName("零调用：hasData=false 且两个数组为空（不是「0 次」）")
    void noCallsMeansNoData() {
        AiUsageVO vo = serviceWith(totalsRow(0, 0, 0, 0, 0, 0), List.of(), List.of())
                .summary(7);

        assertThat(vo.hasData()).isFalse();
        assertThat(vo.totalCalls()).isZero();
        assertThat(vo.byScene()).isEmpty();
        assertThat(vo.byDay()).isEmpty();
    }

    @Test
    @DisplayName("有调用：hasData=true，失败数与「未返回 token 明细」数分别透出，不是 0 通吃")
    void callsExposeCountsSeparately() {
        AiUsageVO.SceneUsage scene = new AiUsageVO.SceneUsage("T-06", 3, 3400, 1);
        AiUsageVO.DayUsage day = new AiUsageVO.DayUsage("2026-12-05", 3, 3400);

        AiUsageVO vo = serviceWith(totalsRow(3, 3400, 2000, 1400, 1, 2), List.of(scene), List.of(day))
                .summary(7);

        assertThat(vo.hasData()).isTrue();
        assertThat(vo.totalCalls()).isEqualTo(3);
        assertThat(vo.totalTokens()).isEqualTo(3400);
        assertThat(vo.promptTokens()).isEqualTo(2000);
        assertThat(vo.completionTokens()).isEqualTo(1400);
        // 失败与「没给 token 明细」是两件不同的事，各自有独立字段（AC-71 的判据）
        assertThat(vo.failedCalls()).isEqualTo(1);
        assertThat(vo.callsWithoutTokens()).isEqualTo(2);
        assertThat(vo.byScene()).hasSize(1);
        assertThat(vo.byScene().get(0).scene()).isEqualTo("T-06");
        assertThat(vo.byDay()).hasSize(1);
    }

    @Test
    @DisplayName("时间窗用自然日：from = 今天 -(N-1)，to = 今天（滑动小时窗会切碎首日）")
    void windowUsesNaturalDays() {
        AiUsageVO to = serviceWith(totalsRow(0, 0, 0, 0, 0, 0), List.of(), List.of()).summary(7);

        java.time.LocalDate today = java.time.LocalDate.now();
        assertThat(to.to()).isEqualTo(today.toString());
        assertThat(to.from()).isEqualTo(today.minusDays(6).toString());
    }
}
