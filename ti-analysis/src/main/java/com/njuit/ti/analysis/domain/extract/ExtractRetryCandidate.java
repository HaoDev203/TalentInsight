package com.njuit.ti.analysis.domain.extract;

import com.njuit.ti.common.enums.SkillExtractState;

import java.util.Objects;

/**
 * 待计算退避的失败帖（由 5.7.3 `PendingExtractReader.dueForRetry` 提供）。
 *
 * <p>只带决定退避所需的三列；JD 正文不进本服务（它只算时刻，不重抽）。
 */
public record ExtractRetryCandidate(long postId, SkillExtractState state, int retryCount) {

    public ExtractRetryCandidate {
        Objects.requireNonNull(state, "抽取状态不能为空");
        if (retryCount < 0) {
            throw new IllegalArgumentException("已重试次数不能为负：" + retryCount);
        }
    }

    public boolean retryable() {
        return state == SkillExtractState.NOT_EXTRACTED && retryCount < 5;
    }
}
