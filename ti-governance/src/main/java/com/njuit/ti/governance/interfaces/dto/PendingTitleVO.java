package com.njuit.ti.governance.interfaces.dto;

import java.util.List;

/**
 * 待归一岗位视图（`GET /job-titles/pending`；plan 6.2；tasks 3.10.2）。
 *
 * <p>AC-06 要求「带建议与理由」——suggestions[] 与 suggestionReason 两字段是本 VO 的核心，
 * 缺一则界面无法解释「为什么建议归一到这个岗位」。
 *
 * <p><b>两者互斥且必居其一</b>（由 `NormalizeService.PendingSuggestion` 的构造期约束保证）：
 * 有建议时 suggestionReason 为 null，无建议时必须给出原因。界面据此显示「加载中」以外的
 * 两种确定状态，而不是一片空白。
 */
public record PendingTitleVO(
        Long id,
        String rawName,
        List<Suggestion> suggestions,
        String suggestionReason) {

    /**
     * @param stdPositionId 建议的标准岗位
     * @param positionName  目标岗位名称（tasks 4.3.2 补：`reason` 只说「为什么命中」——
     *                      精确名 / 别名 / 关键词——不说「归到哪个岗位」，
     *                      界面要把两者并列才读得通，故名称随建议一起下发）
     * @param score         贴合度（0~1；精确名与别名恒 1.0）
     * @param reason        建议理由，可直接展示（`MatchReason.describe()` 原文）
     */
    public record Suggestion(Long stdPositionId, String positionName, double score, String reason) {
    }
}
