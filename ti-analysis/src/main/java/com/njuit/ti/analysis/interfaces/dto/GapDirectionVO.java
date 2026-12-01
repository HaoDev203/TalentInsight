package com.njuit.ti.analysis.interfaces.dto;

import java.util.List;

/**
 * 单个课程缺口方向（plan 6.2 的 {@code gaps[]} 元素；tasks 3.11.2）。
 *
 * <p><b>{@code postCount} / {@code enterpriseCount} 来自后端聚合，不是模型输出</b>
 * （ai-prompts §6.4：「输出里没有岗位数、企业数，这是刻意的」）。前端展示这两个数时，
 * 它们与 MET-09 岗位明细同源，不会出现「同一件事两个值」（BI-11）。
 *
 * @param title                   缺口方向标题（≤12 字）
 * @param tagIds                  依据技能标签 id，可回溯到具体标签（AC-33）
 * @param postCount               支撑岗位数；不可计算时为 null
 * @param enterpriseCount         支撑企业数；不可计算时为 null
 * @param partiallyCoveredCourses 部分覆盖的课程名（可能为空数组 = 完全没有相关课程）
 * @param reason                  支撑数不可计算的原因（BI-12）；可算时为 null
 */
public record GapDirectionVO(String title,
                             List<Long> tagIds,
                             Long postCount,
                             Long enterpriseCount,
                             List<String> partiallyCoveredCourses,
                             String reason) {

    public GapDirectionVO {
        tagIds = tagIds == null ? List.of() : List.copyOf(tagIds);
        partiallyCoveredCourses = partiallyCoveredCourses == null
                ? List.of() : List.copyOf(partiallyCoveredCourses);
    }
}
