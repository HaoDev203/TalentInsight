package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.extract.ExtractRetryCandidate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** 测试替身：首抽/补抽分桶编排，记录 limit 与补抽判定时刻。 */
public final class FakePendingExtractReader implements PendingExtractReader {

    private final List<ExtractRetryCandidate> nextRows = new ArrayList<>();
    private final List<ExtractRetryCandidate> retryRows = new ArrayList<>();
    private Integer lastLimit;
    private Instant lastNow;
    private int callCount;

    public FakePendingExtractReader withNextCandidate(ExtractRetryCandidate candidate) {
        nextRows.add(candidate);
        return this;
    }

    /** 既有补抽用例沿用此方法。 */
    public FakePendingExtractReader withCandidate(ExtractRetryCandidate candidate) {
        retryRows.add(candidate);
        return this;
    }

    public FakePendingExtractReader clear() {
        nextRows.clear();
        retryRows.clear();
        return this;
    }

    @Override
    public List<ExtractRetryCandidate> nextBatch(int limit) {
        lastLimit = limit;
        callCount++;
        return nextRows.stream().limit(limit).toList();
    }

    @Override
    public List<ExtractRetryCandidate> dueForRetry(int limit, Instant now) {
        lastLimit = limit;
        lastNow = now;
        callCount++;
        return retryRows.stream().limit(limit).toList();
    }

    public Integer lastLimit() {
        return lastLimit;
    }

    public Instant lastNow() {
        return lastNow;
    }

    public int callCount() {
        return callCount;
    }
}
