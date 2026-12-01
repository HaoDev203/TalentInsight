package com.njuit.ti.analysis.interfaces.dto;

/**
 * 单项指标视图（`GET /metrics/{metricCode}`；plan 6.2；tasks 3.10.3）。
 *
 * <p>五字段 `{value, delta, deltaType, reason, calculatorVersion}` 是 plan 6.2 的硬判据。
 * <b>BI-12</b>：value=null 时 reason 必填，禁止以 0 代填——不可计算与真实的 0 是两个结论。
 *
 * @param trackBreakdown MET-04 专有：各赛道企业数（含「未判定」），其他指标为 null
 * @param targetRate     MET-04 专有：目标企业占比，其他指标为 null
 */
public record MetricVO(
        Double value,
        Double delta,
        String deltaType,
        String reason,
        String calculatorVersion,
        Object trackBreakdown,
        Double targetRate) {
}
