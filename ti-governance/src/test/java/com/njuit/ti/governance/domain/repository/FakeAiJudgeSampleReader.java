package com.njuit.ti.governance.domain.repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** {@link AiJudgeSampleReader} 的测试替身：按岗位配置代表 JD，并记录取数条数。 */
public final class FakeAiJudgeSampleReader implements AiJudgeSampleReader {

    private final Map<Long, List<String>> samples = new LinkedHashMap<>();
    private final List<Integer> requestedLimits = new ArrayList<>();

    public FakeAiJudgeSampleReader withSamples(long positionId, String... texts) {
        samples.put(positionId, List.of(texts));
        return this;
    }

    @Override
    public List<String> samples(long positionId, int limit) {
        requestedLimits.add(limit);
        return new ArrayList<>(samples.getOrDefault(positionId, List.of()));
    }

    public List<Integer> requestedLimits() {
        return List.copyOf(requestedLimits);
    }
}
