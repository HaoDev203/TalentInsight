package com.njuit.ti.collection.interfaces.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 抽取状态回写报文（`PUT /posts/skill-extract-status`；plan 6.2 逐字对齐；tasks 4.2.3）。
 *
 * <p>四个字段各有归属：{@code postId} 定位行、{@code state} 是事实、
 * {@code retryCount} / {@code nextRetryAt} 是**调用方算出的调度建议**
 * （失败类型只有 analysis 知道：5xx 与解析失败走同一退避，但次数要由它数）。
 *
 * <p><b>没有 {@code extractAt}</b>：那是「什么时候完成的」这一行事实，
 * 由服务端收到 {@code state} 时置 {@code NOW}，不信任调用方时钟。
 *
 * @param items 上限 500 条（plan 6.2）；切批由调用方负责，服务端不代切
 */
public record ExtractStateWriteBackRequest(List<Item> items) {

    public ExtractStateWriteBackRequest {
        items = items == null ? List.of() : List.copyOf(items);
    }

    /**
     * @param state       抽取状态的中文码（{@code 已抽取 / 未抽取 / 无可抽取内容}）
     * @param retryCount  绝对次数（不是增量）：服务端置值，重放不累加
     * @param nextRetryAt ISO-8601 时刻；{@code null} = 转人工，不是「立刻重试」
     */
    public record Item(long postId, String state, int retryCount, LocalDateTime nextRetryAt) {
    }
}
