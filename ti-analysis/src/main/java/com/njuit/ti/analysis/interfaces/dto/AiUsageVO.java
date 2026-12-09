package com.njuit.ti.analysis.interfaces.dto;

import java.util.List;

/**
 * 模型调用用量汇总（`GET /api/v1/analysis/ai-config/usage`；plan 6.2、spec REQ-48、AC-71）。
 *
 * <p><b>{@code hasData} 是独立字段，不是一个「总量为 0」的推论。</b>「这段时间一次都没调用」
 * 与「调用了但都失败」是两件事：前者应当显示「暂无调用记录」，后者要显示失败计数。
 * 把两者都做成 {@code totalCalls=0}，页面就没有办法区分，最终一定显示成「0 次」——
 * 而 0 会被读成「跑过但没消耗」（BI-12 的同一口径）。
 *
 * <p><b>{@code callsWithoutTokens} 单独计数。</b>部分模型不回 {@code usage}，这些调用
 * 计入次数但不计入 token 合计。不单独说明的话，「合计比心里估算的少」会被当成算错，
 * 然后有人去「修」那个本来正确的 SUM。
 *
 * @param hasData            时间窗内是否有任何调用记录
 * @param from               统计起（含），格式 {@code yyyy-MM-dd}
 * @param to                 统计止（含），格式 {@code yyyy-MM-dd}
 * @param totalCalls         调用次数
 * @param totalTokens        token 合计（跳过 NULL）
 * @param promptTokens       提示 token 合计
 * @param completionTokens   补全 token 合计
 * @param failedCalls        结果为「降级」的次数
 * @param callsWithoutTokens 没有 token 明细的次数
 * @param byScene            按模板号分组
 * @param byDay              按日趋势
 */
public record AiUsageVO(
        boolean hasData,
        String from,
        String to,
        long totalCalls,
        long totalTokens,
        long promptTokens,
        long completionTokens,
        long failedCalls,
        long callsWithoutTokens,
        List<SceneUsage> byScene,
        List<DayUsage> byDay) {

    /**
     * 按场景（模板号）分组。
     *
     * @param scene  模板号（T-01~T-06）
     * @param calls  调用次数
     * @param tokens token 合计
     * @param failed 其中降级次数
     */
    public record SceneUsage(String scene, long calls, long tokens, long failed) {
    }

    /**
     * 按日趋势。
     *
     * @param day    日期 {@code yyyy-MM-dd}
     * @param calls  调用次数
     * @param tokens token 合计
     */
    public record DayUsage(String day, long calls, long tokens) {
    }
}
