package com.njuit.ti.analysis.interfaces.dto;

/**
 * 提交 AI 任务的请求体（`POST /api/v1/analysis/ai-tasks`；plan 6.2、5.3.1）。
 *
 * <p>字段与同步端点 `GET /analysis/curriculum-gap` 的查询参数一一对应——
 * 换的是执行方式，不是筛选口径。两边各写一套参数名，等于给「同一个分析两种入口」
 * 留了漂移的口子。
 *
 * @param kind   任务类型；本期只接受 {@code CURRICULUM_GAP}（其余模板尚未接通，见 plan 5.3.1）
 * @param region 区域：命中省名按省、否则按市；空 = 不限
 * @param from   起始月 {@code yyyy-MM}，必填（AC-13）
 * @param to     结束月 {@code yyyy-MM}，必填（AC-13）
 * @param topN   热度标签取前 N 条，缺省 50
 */
public record AiTaskSubmitRequest(String kind, String region, String from, String to, Integer topN) {
}
