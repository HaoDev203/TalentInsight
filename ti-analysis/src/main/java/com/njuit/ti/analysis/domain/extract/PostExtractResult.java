package com.njuit.ti.analysis.domain.extract;

import com.njuit.ti.common.enums.SkillExtractState;

import java.util.List;

/**
 * 一帖的抽取结果（三态：已抽取 / 无可抽取内容 / 未抽取）。
 *
 * <p>{@code reason} 仅在「未抽取」时有值；「无可抽取内容」是正常终态，不带故障原因。
 * 三态不可合并——把「模型故障」写成「没内容」会让 BI-09 的补抽永远不触发。
 */
public record PostExtractResult(long postId, SkillExtractState state, List<RawTag> tags, String reason) {

    public PostExtractResult {
        tags = tags == null ? List.of() : List.copyOf(tags);
    }
}
