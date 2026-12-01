package com.njuit.ti.analysis.interfaces.dto;

import java.util.Map;

/**
 * 口径目录行（`GET /metric-catalog`；plan 6.2 的四字段 `[{metricCode, version, params, isConfirmed}]`；
 * tasks 4.4.10）。
 *
 * <p>{@code name} 比 plan 6.2 多一个字段：目录是给人看的（审计与前端展示），只给 `MET-01`
 * 这种编码等于让每个消费方自己维护一份「编码 → 指标名」的翻译表，而那份表一定会过期。
 *
 * @param params      参数默认值；空对象表示该指标无需参数（不是「参数待补」）
 * @param isConfirmed 该指标的口径参数是否已确认；{@code false} 时看板上应提示「参数为建议值」
 */
public record MetricCatalogVO(String metricCode,
                              String name,
                              String version,
                              Map<String, String> params,
                              boolean isConfirmed) {

    public MetricCatalogVO {
        params = params == null ? Map.of() : Map.copyOf(params);
    }
}
