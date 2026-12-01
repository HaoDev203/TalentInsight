package com.njuit.ti.analysis.interfaces.dto;

import java.util.Map;

/**
 * 看板首屏批量指标视图（`GET /metrics/batch`；plan 6.2；tasks 3.10.3）。
 *
 * <p>一次返回 9 项（MET-01~04、MET-06~10，MET-05 已裁撤）——Phase 4 检查点要求恰 9 行。
 */
public record BatchMetricVO(Map<String, MetricVO> metrics) {
}
