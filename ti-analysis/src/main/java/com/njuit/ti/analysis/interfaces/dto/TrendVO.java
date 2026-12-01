package com.njuit.ti.analysis.interfaces.dto;

import java.util.List;

/**
 * 趋势序列视图（`GET /trends`；plan 6.2；tasks 4.4.4、REQ-13、AC-16/AC-17）。
 *
 * @param metricCode 本端点固定 `MET-01`（岗位数）——趋势口径就是 MET-01 的折线展开，
 *                   回显编码是为了让前端能拿它去查口径目录（`/metric-catalog`）
 * @param points     时间序点；无匹配数据时为空数组
 * @param message    无匹配数据时的提示文案（AC-17「无符合条件数据」）；有数据时为 {@code null}
 */
public record TrendVO(String metricCode, String granularity, List<Point> points, String message) {

    public TrendVO {
        points = List.copyOf(points);
    }

    /**
     * 一个点。
     *
     * @param period 横轴标签：季度粒度 `YYYY-MM-DD`（按天）、年度粒度 `YYYY-MM`（按月）
     * @param value  值；有数据时不会为 null
     * @param reason 值的不可计算原因；本端点不产生该值（无数据整段返回空数组 + {@code message}），
     *               保留字段是为了与 `MetricVO` 的 BI-12 约定同形，前端不必为趋势单独写一套空值处理
     */
    public record Point(String period, Double value, String reason) {
    }
}
