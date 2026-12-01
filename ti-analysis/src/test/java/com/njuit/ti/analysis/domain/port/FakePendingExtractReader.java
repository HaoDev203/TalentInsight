package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.extract.ExtractRetryCandidate;

import java.util.ArrayList;
import java.util.List;

/** {@link PendingExtractReader} 的测试替身：按登记顺序返回到期行，记录被请求的上限。 */
public final class FakePendingExtractReader implements PendingExtractReader {

    private final List<ExtractRetryCandidate> rows = new ArrayList<>();
    private Integer lastLimit;
    private int callCount;

    public FakePendingExtractReader withCandidate(ExtractRetryCandidate candidate) {
        rows.add(candidate);
        return this;
    }

    public FakePendingExtractReader clear() {
        rows.clear();
        return this;
    }

    @Override
    public List<ExtractRetryCandidate> dueForRetry(int limit) {
        lastLimit = limit;
        callCount++;
        return rows.stream().limit(limit).toList();
    }

    public Integer lastLimit() {
        return lastLimit;
    }

    public int callCount() {
        return callCount;
    }
}
