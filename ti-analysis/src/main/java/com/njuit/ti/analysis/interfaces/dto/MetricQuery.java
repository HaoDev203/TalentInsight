package com.njuit.ti.analysis.interfaces.dto;

/**
 * 指标查询入参（`GET /metrics/{code}`、`/metrics/batch`；plan 6.2；tasks 3.10.3）。
 *
 * <p>时间窗与地域为必填口径（AC-13）：from/to 用 YYYY-MM；region 为空表示全省汇总。
 *
 * <p><b>v0.68 补 `enterpriseId` / `tagId`</b>：看板筛选栏的企业与技能下拉自 v0.67 起有选项，
 * 而端点此前只声明了 region / positionId，Spring 对未声明的 query 参数静默忽略——
 * 「选了企业但卡片不动」由此而来。这个 record 只给前端生成类型用（控制器实际走
 * `@RequestParam`），但**它必须与控制器签名同步**，否则前端拿到的类型会少两个可选参数，
 * 调用处只能靠 `as any` 绕过，那正是类型检查该拦住的地方。
 */
public record MetricQuery(
        String metricCodes,
        String region,
        Long enterpriseId,
        Long positionId,
        Long tagId,
        String from,
        String to) {
}
