package com.njuit.ti.analysis.infra.client.dto;

import java.util.List;

/**
 * E-02 回写报文（plan 6.2，逐字对齐）：`{items[{postId, state, retryCount, nextRetryAt}]}`。
 *
 * <p><b>没有 `extractAt`</b>：那是服务端收到状态时置的事实，调用方时钟不可信。
 * 报文模型就地定义，不复用 collection 的 `interfaces.dto`（S-06：避免服务间 DTO 互相依赖）。
 *
 * @param state        SkillExtractState 的中文码（已抽取 / 未抽取 / 无可抽取内容）
 * @param nextRetryAt  ISO-8601 时刻；null = 转人工，不是「立刻重试」
 */
public record ExtractStateWriteRequest(List<Item> items) {

    public ExtractStateWriteRequest {
        items = items == null ? List.of() : List.copyOf(items);
    }

    public record Item(long postId, String state, int retryCount, String nextRetryAt) {
    }
}
