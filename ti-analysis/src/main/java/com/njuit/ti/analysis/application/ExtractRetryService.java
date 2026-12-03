package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.extract.ExtractRetryCandidate;
import com.njuit.ti.analysis.domain.extract.ExtractStateChange;
import com.njuit.ti.common.enums.SkillExtractState;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * 抽取失败退避计算（tasks 3.4.4；SCN-04、REQ-14、AC-19、BI-09、db-design DB-DV-05）。
 *
 * <p>入参是待判定行，输出是 {@link ExtractStateChange} 列表，由 Job 交 3.4.14 回写；
 * **本类不碰 MyBatis / Feign / 不直写 job_post**——analysis 对那张表没有写权限，
 * 且重试状态就落在它的两列上（DB-DV-05：不存在 `skill_extract_retry` 表）。
 *
 * <p>退避 1m → 5m → 30m → 2h；第 5 次失败置 {@code nextRetryAt=null} 转人工，
 * 不落 0、不静默丢弃。所有时刻来自构造注入的 {@link Clock}，用例不 sleep。
 */
@Service
public final class ExtractRetryService {

    private static final List<Duration> BACKOFFS = List.of(
            Duration.ofMinutes(1), Duration.ofMinutes(5),
            Duration.ofMinutes(30), Duration.ofHours(2));
    private static final int MAX_RETRIES = 5;

    private final Clock clock;

    public ExtractRetryService(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "时钟不能为空");
    }

    /** 只处理「未抽取且重试次数 < 5」的行，按入参顺序返回状态变更。 */
    public List<ExtractStateChange> planRetries(List<ExtractRetryCandidate> candidates) {
        if (candidates == null) {
            throw new IllegalArgumentException("待判定行不能为 null（无失败帖请传空列表）");
        }
        List<ExtractStateChange> changes = new ArrayList<>();
        Instant now = clock.instant();
        for (ExtractRetryCandidate candidate : candidates) {
            if (!candidate.retryable()) {
                continue;
            }
            int nextCount = candidate.retryCount() + 1;
            Instant nextRetryAt = nextCount >= MAX_RETRIES
                    ? null
                    : now.plus(BACKOFFS.get(nextCount - 1));
            changes.add(new ExtractStateChange(candidate.postId(), SkillExtractState.NOT_EXTRACTED,
                    nextCount, nextRetryAt));
        }
        return List.copyOf(changes);
    }
}
