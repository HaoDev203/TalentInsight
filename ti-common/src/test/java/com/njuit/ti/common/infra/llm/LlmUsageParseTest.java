package com.njuit.ti.common.infra.llm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 5.5.7：用量解析与上报（D-43、AC-70）。
 *
 * <p><b>最要紧的一条是「缺 usage 记 null 不记 0」。</b>把「没给数」写成 0，会让近 7 日
 * 总量系统性偏低而无人察觉——这与 BI-12「不可计算不得显示 0」是同一条规矩。
 */
@DisplayName("5.5.7 用量解析与上报（D-43 · AC-70）")
class LlmUsageParseTest {

    private static final LlmRequest REQUEST = LlmRequest.of("T-06@v1", "提示词正文", "{}");

    private static final String BODY_WITH_USAGE = "{\"choices\":[{\"message\":{\"content\":\"{}\"}}],"
            + "\"usage\":{\"prompt_tokens\":120,\"completion_tokens\":80,\"total_tokens\":200}}";

    private static final String BODY_WITHOUT_USAGE =
            "{\"choices\":[{\"message\":{\"content\":\"{}\"}}]}";

    private static LlmProperties configured() {
        LlmProperties p = new LlmProperties();
        p.setBaseUrl("http://llm.local/v1/chat/completions");
        p.setModel("deepseek-chat");
        p.setTimeoutMs(100);
        p.setMaxRetries(0);
        return p;
    }

    private static HttpLlmClient client(LlmTransport transport, List<LlmUsageRecord> sink) {
        return new HttpLlmClient(new StaticLlmConfigSource(configured()), transport, sink::add);
    }

    @Test
    @DisplayName("响应带 usage：三个 token 数原样上报，并带模型名与模板号（去掉 @v1）")
    void reportsTokens() {
        List<LlmUsageRecord> records = new ArrayList<>();
        client((json, ms) -> new LlmTransport.LlmHttpResponse(200, BODY_WITH_USAGE), records)
                .call(REQUEST);

        assertThat(records).hasSize(1);
        LlmUsageRecord record = records.get(0);
        assertThat(record.scene()).isEqualTo("T-06");
        assertThat(record.model()).isEqualTo("deepseek-chat");
        assertThat(record.promptTokens()).isEqualTo(120);
        assertThat(record.completionTokens()).isEqualTo(80);
        assertThat(record.totalTokens()).isEqualTo(200);
        assertThat(record.success()).isTrue();
        assertThat(record.reason()).isNull();
    }

    @Test
    @DisplayName("响应无 usage：三个 token 记 null，不记 0（0 会被读成「跑过但没消耗」）")
    void missingUsageIsNull() {
        List<LlmUsageRecord> records = new ArrayList<>();
        client((json, ms) -> new LlmTransport.LlmHttpResponse(200, BODY_WITHOUT_USAGE), records)
                .call(REQUEST);

        assertThat(records).hasSize(1);
        LlmUsageRecord record = records.get(0);
        assertThat(record.promptTokens()).isNull();
        assertThat(record.completionTokens()).isNull();
        assertThat(record.totalTokens()).isNull();
        assertThat(record.success()).isTrue();
    }

    @Test
    @DisplayName("usage 只给一半字段：整体按「未提供」记 null，不拼凑（半个数比没数更糟）")
    void partialUsageIsTreatedAsAbsent() {
        // 变异验证补的用例（2026-12-05）：原先只有「三字段齐全」与「完全无 usage」两例，
        // 把「任一字段非整数即 return null」改成 return [0,0,0] 测试仍是绿的——
        // 那条分支当时没有任何用例经过。只给 prompt_tokens 正是最容易出现的半截响应
        // （部分兼容实现只回输入侧计数），若照单收下，总量就等于凭空把输出侧记成 0。
        String partial = "{\"choices\":[{\"message\":{\"content\":\"{}\"}}],"
                + "\"usage\":{\"prompt_tokens\":120}}";
        List<LlmUsageRecord> records = new ArrayList<>();
        client((json, ms) -> new LlmTransport.LlmHttpResponse(200, partial), records)
                .call(REQUEST);

        assertThat(records).hasSize(1);
        LlmUsageRecord record = records.get(0);
        assertThat(record.promptTokens()).isNull();
        assertThat(record.completionTokens()).isNull();
        assertThat(record.totalTokens()).isNull();
        assertThat(record.success()).isTrue();
    }

    @Test
    @DisplayName("usage 字段值不是整数（字符串/null）：同样按未提供处理，不抛异常")
    void nonIntegerUsageIsTreatedAsAbsent() {
        String weird = "{\"choices\":[{\"message\":{\"content\":\"{}\"}}],"
                + "\"usage\":{\"prompt_tokens\":\"120\",\"completion_tokens\":null,\"total_tokens\":200}}";
        List<LlmUsageRecord> records = new ArrayList<>();
        // 正文已拿到，统计字段坏了不该让调用失败——这是「计量是旁路」的最小体现
        ExtractResult result = client((json, ms) -> new LlmTransport.LlmHttpResponse(200, weird), records)
                .call(REQUEST);

        assertThat(result.isUnavailable()).isFalse();
        assertThat(records).hasSize(1);
        assertThat(records.get(0).totalTokens()).isNull();
    }

    @Test
    @DisplayName("请求发出后失败：同样落一行，结果=降级并带原因（失败的调用也可能计费）")
    void failureStillRecorded() {
        List<LlmUsageRecord> records = new ArrayList<>();
        client((json, ms) -> new LlmTransport.LlmHttpResponse(503, ""), records).call(REQUEST);

        assertThat(records).hasSize(1);
        LlmUsageRecord record = records.get(0);
        assertThat(record.success()).isFalse();
        assertThat(record.reason()).contains("503");
        assertThat(record.promptTokens()).isNull();
    }

    @Test
    @DisplayName("前置拦截（未配置地址）不上报：那不是一次调用尝试，记进去会让次数虚高")
    void preflightRejectionNotRecorded() {
        List<LlmUsageRecord> records = new ArrayList<>();
        LlmProperties unconfigured = new LlmProperties();
        HttpLlmClient unconfiguredClient = new HttpLlmClient(
                new StaticLlmConfigSource(unconfigured),
                (json, ms) -> new LlmTransport.LlmHttpResponse(200, BODY_WITH_USAGE),
                records::add);

        assertThat(unconfiguredClient.call(REQUEST).isUnavailable()).isTrue();
        assertThat(records).isEmpty();
    }

    @Test
    @DisplayName("用量上报自己抛异常：调用结果不受影响（旁路不得反噬主流程）")
    void sinkFailureDoesNotBreakCall() {
        HttpLlmClient brokenSinkClient = new HttpLlmClient(
                new StaticLlmConfigSource(configured()),
                (json, ms) -> new LlmTransport.LlmHttpResponse(200, BODY_WITH_USAGE),
                record -> {
                    throw new IllegalStateException("数据库挂了");
                });

        ExtractResult result = brokenSinkClient.call(REQUEST);

        assertThat(result.isUnavailable()).isFalse();
        assertThat(result.content()).isEqualTo("{}");
    }
}
