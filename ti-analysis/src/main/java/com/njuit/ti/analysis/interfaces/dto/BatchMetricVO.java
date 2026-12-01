package com.njuit.ti.analysis.interfaces.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

/**
 * 看板首屏批量指标视图（`GET /metrics/batch`；plan 6.2；tasks 3.10.3）。
 *
 * <p>一次返回 9 项（MET-01~04、MET-06~10，MET-05 已裁撤）——Phase 4 检查点要求恰 9 行。
 *
 * <p>示例值取 <b>AC-47</b> 的验收数据，不是随机占位：当期岗位需求总量 1000（MET-01）、
 * AI 协同岗位 347（MET-03 = 347 ÷ 1000 = 34.7%，同比 PP 差 6.2）。理由很实际——
 * 文档上的示例是前端联调时的第一份「期望响应」，写 `foo`/`123` 既不能验算也不能对账，
 * 而 `34.7` 这个数还能顺手把「占比是百分数还是小数」这个常年歧义钉死。
 */
public record BatchMetricVO(
        @Schema(description = "九项指标，键为 MET 编码（MET-05 已裁撤，故只出现 9 个键）",
                example = "{\"MET-01\":{\"value\":1000.0,\"delta\":12.5,\"deltaType\":\"PCT\","
                        + "\"reason\":null,\"calculatorVersion\":\"v1\",\"trackBreakdown\":null,"
                        + "\"targetRate\":null},\"MET-03\":{\"value\":34.7,\"delta\":6.2,"
                        + "\"deltaType\":\"PP\",\"reason\":null,\"calculatorVersion\":\"v1\","
                        + "\"trackBreakdown\":null,\"targetRate\":null}}")
        Map<String, MetricVO> metrics) {
}
