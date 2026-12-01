package com.njuit.ti.analysis.domain.extract;

import com.njuit.ti.common.enums.SkillExtractState;

import java.time.Instant;
import java.util.Objects;

/**
 * 抽取状态回写变更（3.4.14 端口的入参；plan 6.2 的四字段报文）。
 *
 * <p>四个字段与跨服务报文逐字对应：{@code postId / state / retryCount / nextRetryAt}。
 * **不携带 {@code extractAt}**——服务端时间才是可信的，调用方时钟改不动。
 * {@code nextRetryAt=null} 表示转人工复核，不是「立刻重试」。
 */
public record ExtractStateChange(long postId, SkillExtractState state,
                                 int retryCount, Instant nextRetryAt) {

    public ExtractStateChange {
        Objects.requireNonNull(state, "抽取状态不能为空");
        if (retryCount < 0) {
            throw new IllegalArgumentException("重试次数不能为负：" + retryCount);
        }
    }
}
