package com.njuit.ti.governance.interfaces.dto;

/**
 * 一条 T-02 映射建议（`POST /governance/tags/suggest` 响应；ai-prompts §2.3）。
 *
 * <p>`targetTagId` 为 null 表示「没有可映射目标」——可能是模型判无匹配、非技能词、
 * 需拆分，或响应解析失败。`reason` 必须原样展示，前端不得把 null 改写成「无」，
 * 否则「没算出建议」与「算了没命中」在界面上又混成一团（BI-09 / AC-55）。
 *
 * @param tagId         外部技能标签 id
 * @param targetTagId   建议指向的课程标签 id；无建议为 null
 * @param confidence    置信度 0~1；无建议为 null
 * @param decision      suggest / no_match / not_a_skill / parse_error
 * @param reason        模型给出的理由，或降级原因
 * @param lowConfidence 置信度 < 0.60，前端不默认选中（ai-prompts §2.4）
 */
public record TagSuggestionVO(Long tagId, Long targetTagId, Double confidence,
                              String decision, String reason, boolean lowConfidence) {
}
