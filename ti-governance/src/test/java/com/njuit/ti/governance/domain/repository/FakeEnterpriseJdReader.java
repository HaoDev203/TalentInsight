package com.njuit.ti.governance.domain.repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** {@link EnterpriseJdReader} 的测试替身。 */
public final class FakeEnterpriseJdReader implements EnterpriseJdReader {

    private final Map<Long, List<JdFeature>> byEnterprise = new LinkedHashMap<>();
    private final List<Integer> requestedLimits = new ArrayList<>();

    public FakeEnterpriseJdReader withJds(long enterpriseId, JdFeature... jds) {
        byEnterprise.put(enterpriseId, List.of(jds));
        return this;
    }

    @Override
    public List<JdFeature> recentJds(long enterpriseId, int limit) {
        requestedLimits.add(limit);
        return new ArrayList<>(byEnterprise.getOrDefault(enterpriseId, List.of()));
    }

    public List<Integer> requestedLimits() {
        return List.copyOf(requestedLimits);
    }
}
