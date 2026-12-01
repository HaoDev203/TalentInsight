package com.njuit.ti.analysis.interfaces.dto;

/**
 * 指标查询入参（`GET /metrics/{code}`、`/metrics/batch`；plan 6.2；tasks 3.10.3）。
 *
 * <p>时间窗与地域为必填口径（AC-13）：from/to 用 YYYY-MM；region 为空表示全省汇总。
 */
public record MetricQuery(
        String metricCodes,
        String region,
        Long positionId,
        String from,
        String to) {
}
