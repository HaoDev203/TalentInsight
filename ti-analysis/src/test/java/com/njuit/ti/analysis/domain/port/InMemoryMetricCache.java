package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.metric.MetricValue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * {@link MetricCache} 的内存替身（tasks 2.5.2 的替身规约）。
 *
 * <p>按注入的 {@link Clock} 判过期，<b>不用 {@code Thread.sleep}</b>：
 * 退避与 TTL 的用例都靠拨钟，靠真等会让测试既慢又偶发。
 *
 * <p>按前缀失效时记录最后一次前缀，供断言「走的是前缀删而不是 {@code keys *}」。
 */
public final class InMemoryMetricCache implements MetricCache {

    private record Entry(MetricValue value, Instant expiresAt) {
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Clock clock;
    private String lastEvictedPrefix;

    public InMemoryMetricCache() {
        this(Clock.systemUTC());
    }

    public InMemoryMetricCache(Clock clock) {
        this.clock = clock;
    }

    @Override
    public Optional<MetricValue> get(String key) {
        Entry entry = entries.get(key);
        if (entry == null) {
            return Optional.empty();
        }
        if (!clock.instant().isBefore(entry.expiresAt())) {
            entries.remove(key);
            return Optional.empty();
        }
        return Optional.of(entry.value());
    }

    @Override
    public void put(String key, MetricValue value, Duration ttl) {
        if (ttl == null || ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("TTL 必须为正：" + ttl);
        }
        entries.put(key, new Entry(value, clock.instant().plus(ttl)));
    }

    @Override
    public int evictByPrefix(String prefix) {
        lastEvictedPrefix = prefix;
        int before = entries.size();
        entries.keySet().removeIf(key -> key.startsWith(prefix));
        return before - entries.size();
    }

    /** 最后一次失效使用的前缀；从未失效时为 {@code null}。 */
    public String lastEvictedPrefix() {
        return lastEvictedPrefix;
    }

    public int size() {
        return entries.size();
    }
}
