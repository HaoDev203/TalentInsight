package com.njuit.ti.analysis.domain.gap;

import java.util.List;
import java.util.Objects;

/**
 * 单个课程缺口方向（plan 6.2 的 {@code gaps[]} 元素；tasks 3.11.2）。
 *
 * <p><b>字段来源严格区分：</b>{@code title} / {@code tagIds} / {@code partiallyCoveredCourses}
 * 来自模型归纳（T-06 输出）；{@code postCount} / {@code enterpriseCount} <b>由后端按 tagIds 聚合回填</b>。
 * ai-prompts §6.4 明写「输出里没有岗位数、企业数，这是刻意的」——模型没有数据库，让它给数字就是让它猜，
 * 而猜出来的数字会被当成统计结果展示出去（BI-11：与 MET-09 的岗位明细对不上）。
 *
 * <p><b>为什么不带优先级/编号/建议正文</b>：D-16 不适用、REQ-28/29 仍空号——v2.3 恢复的只是
 * 「缺哪方面」，不是「该怎么改」。类型上不提供这些字段，比文档里写「不要用」可靠。
 *
 * @param title                    缺口方向标题（如「数据治理」），来自模型，≤12 字
 * @param tagIds                   依据技能标签，来自模型，且必须 ⊆ 输入标签集合（越界整条丢弃）
 * @param postCount                支撑岗位数，后端按 tagIds 回填；无法聚合时为 null + reason
 * @param enterpriseCount          支撑企业数，同上
 * @param partiallyCoveredCourses  部分覆盖的课程名，来自模型，且必须 ⊆ 输入课程名集合（越界逐个剔除）
 * @param reason                   postCount/enterpriseCount 不可计算的原因（BI-12）；可算时为 null
 */
public record GapDirection(String title,
                           List<Long> tagIds,
                           Long postCount,
                           Long enterpriseCount,
                           List<String> partiallyCoveredCourses,
                           String reason) {

    public GapDirection {
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("缺口方向标题不能为空");
        }
        Objects.requireNonNull(tagIds, "缺口方向的标签集合不能为 null（无标签请用空列表）");
        if (tagIds.isEmpty()) {
            throw new IllegalArgumentException(
                    "缺口方向必须至少依据一个标签：「" + title + "」没有可回溯的依据，丢弃");
        }
        tagIds = List.copyOf(tagIds);
        partiallyCoveredCourses = partiallyCoveredCourses == null
                ? List.of() : List.copyOf(partiallyCoveredCourses);
        if ((postCount == null || enterpriseCount == null)
                && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException(
                    "岗位数或企业数不可计算时必须说明原因（BI-12）：" + title);
        }
    }
}
