package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.gap.CurriculumGapResult;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** {@link CurriculumGapCache} 的测试替身：内存 Map，记录写入的键与 TTL。 */
public final class FakeCurriculumGapCache implements CurriculumGapCache {

    private final Map<String, CurriculumGapResult> store = new LinkedHashMap<>();
    private final Map<String, Duration> ttls = new LinkedHashMap<>();
    private int putCount;

    @Override
    public Optional<CurriculumGapResult> get(String key) {
        return Optional.ofNullable(store.get(key));
    }

    @Override
    public void put(String key, CurriculumGapResult value, Duration ttl) {
        if (ttl == null || ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("TTL 必须为正：" + ttl);
        }
        store.put(key, value);
        ttls.put(key, ttl);
        putCount++;
    }

    public int putCount() {
        return putCount;
    }

    public Duration ttlOf(String key) {
        return ttls.get(key);
    }

    public void clear() {
        store.clear();
        ttls.clear();
        putCount = 0;
    }
}
