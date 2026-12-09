package com.njuit.ti.collection.interfaces.dto;

import java.util.List;

/**
 * 字段映射建议响应（`POST /import-tasks/{id}/field-map/suggest`；plan 6.2；tasks 6.5.4；ai-prompts §5）。
 *
 * <p><b>字段名与 {@link FieldMappingRequest.Mapping} 反向对齐</b>：建议里 {@code sourceColumn} 是
 * 模板表头、{@code targetField} 是系统列，正好是提交映射时的「源列 → 目标字段」，
 * 前端可以把建议原样填进映射面板、用户点确认后直接提交，不必再做一次字段名翻译。
 *
 * <p><b>建议不是映射</b>：本响应不推进任务状态、不落库（`imp_field_map` 已由 DB-CUT-02 裁撤）。
 * 用户不确认，建议就只是一份展示内容。
 *
 * @param suggestions  建议条目；别名命中与模型补充的混在一起，靠 {@code matchType} 区分来源
 * @param unrecognized 仍无法映射的表头（照原样列出，不替用户决定）
 * @param modelReason  模型不可用 / 返回不可解析时的原因；别名已给全时为空
 * @param cities       本批出现过的城市（去重，≤20）。用作「这些企业将全部记入某省」的证据：
 *                     省份是整批常量，跨省文件会把后一个省的企业标错，列出城市能让用户自己发现
 */
public record FieldMappingSuggestionVO(List<Suggestion> suggestions,
                                       List<String> unrecognized,
                                       String modelReason,
                                       List<String> cities) {

    public FieldMappingSuggestionVO {
        suggestions = suggestions == null ? List.of() : List.copyOf(suggestions);
        unrecognized = unrecognized == null ? List.of() : List.copyOf(unrecognized);
        cities = cities == null ? List.of() : List.copyOf(cities);
    }

    /**
     * 一条建议。
     *
     * @param sourceColumn 模板表头
     * @param targetField  系统列（`ImportTemplateColumns.STANDARD_HEADERS` 的键）
     * @param matchType    {@code 完全匹配 / 语义匹配 / 待确认}（ai-prompts §5.3）
     * @param confidence   0~1；别名命中固定 1.0，模型未给时为 null（不编造一个数）
     * @param reason       模型给的理由；别名命中为空串
     */
    public record Suggestion(String sourceColumn, String targetField, String matchType,
                             Double confidence, String reason) {
    }
}
