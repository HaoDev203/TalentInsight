package com.njuit.ti.analysis.infra.adapter;

import com.njuit.ti.common.infra.llm.LlmUsageRecord;
import com.njuit.ti.common.infra.llm.LlmUsageSink;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * 调用用量落库（tasks 4.4.19；spec REQ-48、D-43、AC-70）。
 *
 * <p><b>为什么在 analysis 而不是 ti-common</b>：ti-common 是纯库，不应依赖 JDBC；
 * 而且 {@code ai_call_log} 的授权只给 {@code ti_analysis}（V9），别的服务本来也写不进去。
 *
 * <p><b>失败自己吞、只记日志</b>：{@code HttpLlmClient} 已经兜了一层，这里再兜一层不是为了
 * 冗余——直接调用本类（不经客户端）的地方也存在，而「计量写失败导致业务失败」是本条需求
 * 明确要避免的事。
 *
 * <p><b>时间用 {@code occurred_at} 而不是 {@code created_at}：</b>表上没有 created_at，
 * 且用量统计要的是「调用发生在哪一刻」——重试跨了几秒时，两者会落到不同的小时里。
 */
@Repository
public class JdbcLlmUsageRecorder implements LlmUsageSink {

    private static final Logger log = LoggerFactory.getLogger(JdbcLlmUsageRecorder.class);

    private static final String INSERT = """
            INSERT INTO ai_call_log
                (scene, model, prompt_tokens, completion_tokens, total_tokens,
                 latency_ms, result, reason, task_id, occurred_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    /** {@code null} = 当前上下文没有 DataSource；此时 {@link #record} 直接丢弃（计量是旁路）。 */
    private final JdbcTemplate jdbc;

    /**
     * 容器构造：{@code JdbcTemplate} 惰性取。
     *
     * <p><b>不能写 {@code @ConditionalOnBean(JdbcTemplate.class)}</b>：该条件在组件扫描期求值，
     * 早于数据源自动配置，恒为 false → 本 bean 不存在 → 用量永远不落库，
     * 而 {@code LlmUsageSink} 会静默落到 ti-common 的 {@code NOOP}。
     * 那种「埋点看起来接了、实际一行没写」的故障，只有等到页面上永远是「暂无调用记录」才被发现。
     */
    @Autowired
    public JdbcLlmUsageRecorder(ObjectProvider<JdbcTemplate> jdbcProvider) {
        this.jdbc = jdbcProvider.getIfAvailable();
    }

    /** 测试/嵌入式构造：直接给一个模板。 */
    public JdbcLlmUsageRecorder(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(LlmUsageRecord record) {
        if (jdbc == null) {
            log.debug("当前上下文没有数据源，用量不入库：scene={}", record.scene());
            return;
        }
        try {
            jdbc.update(INSERT,
                    record.scene(),
                    record.model(),
                    record.promptTokens(),
                    record.completionTokens(),
                    record.totalTokens(),
                    Math.max(0L, record.latencyMs()),
                    record.success() ? "成功" : "降级",
                    record.reason(),
                    record.taskId(),
                    LocalDateTime.ofInstant(Instant.now(), ZoneId.systemDefault()));
        } catch (Exception e) {
            // 计量是旁路：写不进去就丢这一行，不能让它把一次成功的分析变成失败
            log.warn("用量落库失败（不影响本次调用）scene={} model={}：{}",
                    record.scene(), record.model(), e.toString());
        }
    }
}
