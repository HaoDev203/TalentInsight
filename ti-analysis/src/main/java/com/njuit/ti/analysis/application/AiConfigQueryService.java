package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.interfaces.dto.AiUsageVO;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 调用用量汇总（tasks 4.4.19；spec REQ-48、AC-71、plan 6.2）。
 *
 * <p><b>为什么单独一个 service 而不塞进 controller。</b>这里有三条 SQL 与一个「有没有数据」
 * 的判定，塞进 controller 会让那个类同时负责权限、参数校验、SQL 与视图拼装；
 * 而它还要被 4.4.17 用可控时钟测，独立出来才测得住。
 *
 * <p><b>{@code hasData} 由 {@code totalCalls > 0} 决定，但必须显式放进 VO。</b>
 * 前端若自己用 {@code totalCalls === 0} 推断，就会把「查过但没数据」与「有数据但全失败」
 * 混成同一句「暂无调用记录」。服务端给出这个字段，页面就没有推断的空间。
 *
 * <p><b>时间窗用「from 当天 00:00 起」而不是「N×24 小时前」：</b>管理员看的是「近 7 天」
 * 这种自然日概念，用滑动小时窗会让今天的部分数据被切成两半，页面上的「按日趋势」
 * 出现一个不完整的首日。
 */
@Service
public class AiConfigQueryService {

    /** 默认时间窗（天）。与 plan 6.2 的 `days` 默认值一致。 */
    public static final int DEFAULT_DAYS = 7;

    /** 上限：再长就不是「用量看板」而是「历史归档查询」，且会拖慢按日分组。 */
    public static final int MAX_DAYS = 90;

    /** {@code null} = 当前上下文没有 DataSource；此时 {@link #summary} 返回空结构而非 500。 */
    private final JdbcTemplate jdbc;

    /**
     * 容器构造：{@code JdbcTemplate} 惰性取。
     *
     * <p>同样不能用 {@code @ConditionalOnBean}——它在扫描期求值、早于数据源自动配置，
     * 会让用量端点永远落到「无数据源」分支，页面永远是「暂无调用记录」。
     */
    @Autowired
    public AiConfigQueryService(ObjectProvider<JdbcTemplate> jdbcProvider) {
        this.jdbc = jdbcProvider.getIfAvailable();
    }

    /** 测试构造：直接给一个模板。 */
    public AiConfigQueryService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 汇总近 N 天的调用用量。
     *
     * @param days 天数（1..90）；越界抛 {@code 40001}
     */
    public AiUsageVO summary(Integer days) {
        if (jdbc == null) {
            // 看板挂掉不该拖垮配置页：没有数据源时给「无数据」的空结构，而不是 500
            return new AiUsageVO(false, "", "", 0, 0, 0, 0, 0, 0, List.of(), List.of());
        }
        int window = normalize(days);
        LocalDate today = LocalDate.now();
        LocalDate from = today.minusDays(window - 1L);
        LocalDateTime fromTime = from.atStartOfDay();

        Totals totals = totals(fromTime);
        List<AiUsageVO.SceneUsage> byScene = byScene(fromTime);
        List<AiUsageVO.DayUsage> byDay = byDay(fromTime);

        return new AiUsageVO(
                totals.calls() > 0,
                from.toString(),
                today.toString(),
                totals.calls(),
                totals.totalTokens(),
                totals.promptTokens(),
                totals.completionTokens(),
                totals.failed(),
                totals.withoutTokens(),
                byScene,
                byDay);
    }

    /** 缺省与上限在这里收口：controller 只做权限，不重复判断数值范围。 */
    static int normalize(Integer days) {
        if (days == null) {
            return DEFAULT_DAYS;
        }
        if (days < 1 || days > MAX_DAYS) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "days 必须在 1~" + MAX_DAYS + " 之间：" + days);
        }
        return days;
    }

    private Totals totals(LocalDateTime from) {
        String sql = """
                SELECT COUNT(*)                                                       AS calls,
                       COALESCE(SUM(total_tokens), 0)                                 AS total_tokens,
                       COALESCE(SUM(prompt_tokens), 0)                                AS prompt_tokens,
                       COALESCE(SUM(completion_tokens), 0)                            AS completion_tokens,
                       COALESCE(SUM(CASE WHEN result = '降级' THEN 1 ELSE 0 END), 0)  AS failed,
                       COALESCE(SUM(CASE WHEN total_tokens IS NULL THEN 1 ELSE 0 END), 0) AS without_tokens
                FROM ai_call_log
                WHERE occurred_at >= ?
                """;
        return jdbc.queryForObject(sql, (rs, rowNum) -> new Totals(
                rs.getLong("calls"),
                rs.getLong("total_tokens"),
                rs.getLong("prompt_tokens"),
                rs.getLong("completion_tokens"),
                rs.getLong("failed"),
                rs.getLong("without_tokens")), from);
    }

    private List<AiUsageVO.SceneUsage> byScene(LocalDateTime from) {
        String sql = """
                SELECT scene,
                       COUNT(*)                                                      AS calls,
                       COALESCE(SUM(total_tokens), 0)                                AS tokens,
                       COALESCE(SUM(CASE WHEN result = '降级' THEN 1 ELSE 0 END), 0) AS failed
                FROM ai_call_log
                WHERE occurred_at >= ?
                GROUP BY scene
                ORDER BY calls DESC, scene
                """;
        List<AiUsageVO.SceneUsage> rows = new ArrayList<>();
        jdbc.query(sql, rs -> {
            rows.add(new AiUsageVO.SceneUsage(
                    rs.getString("scene"),
                    rs.getLong("calls"),
                    rs.getLong("tokens"),
                    rs.getLong("failed")));
        }, from);
        return rows;
    }

    private List<AiUsageVO.DayUsage> byDay(LocalDateTime from) {
        String sql = """
                SELECT DATE(occurred_at)                    AS day,
                       COUNT(*)                             AS calls,
                       COALESCE(SUM(total_tokens), 0)       AS tokens
                FROM ai_call_log
                WHERE occurred_at >= ?
                GROUP BY DATE(occurred_at)
                ORDER BY day
                """;
        List<AiUsageVO.DayUsage> rows = new ArrayList<>();
        jdbc.query(sql, rs -> {
            rows.add(new AiUsageVO.DayUsage(
                    rs.getDate("day").toLocalDate().toString(),
                    rs.getLong("calls"),
                    rs.getLong("tokens")));
        }, from);
        return rows;
    }

    /** 汇总的中间结果；字段名与 SQL 别名一致，读代码时不必来回对照。 */
    private record Totals(long calls, long totalTokens, long promptTokens,
                          long completionTokens, long failed, long withoutTokens) {
    }
}
