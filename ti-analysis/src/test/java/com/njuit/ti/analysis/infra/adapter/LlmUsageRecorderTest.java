package com.njuit.ti.analysis.infra.adapter;

import com.njuit.ti.common.infra.llm.LlmUsageRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * tasks 4.4.19 / AC-70：用量落库的参数口径（spec D-43）。
 *
 * <p><b>为什么直接断言 SQL 参数而不是查库。</b>「token 缺明细时写 NULL 还是 0」这条判据
 * 只有看到真正传进 {@code INSERT} 的值才能证死；查库回读时 0 与 NULL 在多数客户端里
 * 都会变成「0」，恰好把这条判据抹平。
 *
 * <p>另两条：结果列是「成功/降级」（表的 CHECK 只认这两个值）；写库失败**不冒泡**——
 * 计量是旁路，不能因为日志表写不进去就让一次成功的分析失败。
 */
@DisplayName("4.4.19 用量落库（AC-70 · D-43）")
class LlmUsageRecorderTest {

    @Test
    @DisplayName("成功调用：三个 token 与「成功」原样落库")
    void insertsSuccessRow() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        new JdbcLlmUsageRecorder(jdbc).record(
                new LlmUsageRecord("T-06", "deepseek-chat", 120, 80, 200, 1234, true, null, "task-1"));

        ArgumentCaptor<Object> args = captureArguments(jdbc, 10);
        List<Object> values = args.getAllValues();
        assertThat(values.subList(0, 9)).containsExactly(
                "T-06", "deepseek-chat", 120, 80, 200, 1234L, "成功", null, "task-1");
        assertThat(values.get(9)).isInstanceOf(java.time.LocalDateTime.class);
    }

    @Test
    @DisplayName("响应未带 usage：写 NULL，不写 0（0 会被读成「跑过但没消耗」）")
    void nullTokensStoredAsNull() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        new JdbcLlmUsageRecorder(jdbc).record(
                new LlmUsageRecord("T-06", "m", null, null, null, 10, true, null, null));

        ArgumentCaptor<Object> args = captureArguments(jdbc, 10);
        List<Object> values = args.getAllValues();
        assertThat(values.get(2)).isNull();
        assertThat(values.get(3)).isNull();
        assertThat(values.get(4)).isNull();
    }

    @Test
    @DisplayName("降级调用：结果列是「降级」并带原因")
    void insertsFailureRow() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        new JdbcLlmUsageRecorder(jdbc).record(
                new LlmUsageRecord("T-06", "m", null, null, null, 10, false, "http-503 | traceId=x", null));

        ArgumentCaptor<Object> args = captureArguments(jdbc, 10);
        assertThat(args.getAllValues().get(6)).isEqualTo("降级");
        assertThat(args.getAllValues().get(7).toString()).contains("503");
    }

    @Test
    @DisplayName("写库失败不冒泡：旁路不得反噬主流程")
    void swallowDatabaseFailure() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString(), any(Object[].class)))
                .thenThrow(new RuntimeException("表不存在"));

        assertThatCode(() -> new JdbcLlmUsageRecorder(jdbc).record(
                new LlmUsageRecord("T-06", "m", 1, 1, 2, 5, true, null, null)))
                .doesNotThrowAnyException();
    }

    /** 捕获 {@code jdbc.update(sql, args...)} 的变参；本类只调用这一处，故断言很稳。 */
    private static ArgumentCaptor<Object> captureArguments(JdbcTemplate jdbc, int expectedCount) {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(jdbc).update(anyString(), captor.capture(), captor.capture(), captor.capture(),
                captor.capture(), captor.capture(), captor.capture(), captor.capture(),
                captor.capture(), captor.capture(), captor.capture());
        assertThat(captor.getAllValues()).hasSize(expectedCount);
        return captor;
    }
}
