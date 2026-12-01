package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MetricCode;
import com.njuit.ti.analysis.domain.metric.MetricValue;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.port.InMemoryMetricCache;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 指标缓存（tasks 3.3.13；SCN-03、REQ-13、AC-56、plan 4.4）。
 *
 * <p>判据：
 * <ol>
 *   <li><b>TTL 10 分钟</b>——到期即失效，靠拨钟断言，不 sleep；</li>
 *   <li><b>键含口径版本</b>——口径变更后旧键自然不再命中，不需要人工清缓存；</li>
 *   <li><b>命中与未命中结果一致</b>——缓存只改变耗时，不改变数值；</li>
 *   <li><b>导入完成后按前缀批量失效</b>——不是 {@code keys *}，端口只暴露前缀删。</li>
 * </ol>
 */
class MetricCacheServiceTest {

    private static final MonthPeriod FROM = MonthPeriod.of(2026, 7);
    private static final MonthPeriod TO = MonthPeriod.of(2026, 9);
    private static final MetricValue SAMPLE = new MetricValue(100.0, 25.0,
            com.njuit.ti.analysis.domain.metric.DeltaType.YOY, null,
            MetricCalculator.CALCULATOR_VERSION);

    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-30T00:00:00Z"));
    private final InMemoryMetricCache cache = new InMemoryMetricCache(clock);
    private final MetricCacheService service = new MetricCacheService(cache);

    private static MetricFilter filter() {
        return new MetricFilter(FROM, TO, "江苏", null, null, null, null);
    }

    @Nested
    @DisplayName("TTL")
    class Ttl {

        @Test
        @DisplayName("默认 TTL 为 10 分钟；9 分钟仍命中，10 分钟后过期")
        void expiresAfterTenMinutes() {
            service.put(MetricCode.MET_01, filter(), SAMPLE);

            clock.advance(Duration.ofMinutes(9));
            assertThat(service.get(MetricCode.MET_01, filter())).isPresent();

            clock.advance(Duration.ofMinutes(1));
            assertThat(service.get(MetricCode.MET_01, filter())).isEmpty();
        }

        @Test
        @DisplayName("TTL 从构造注入读取，非零即可覆盖默认值")
        void ttlIsConfigurable() {
            MetricCacheService shortLived = new MetricCacheService(cache, Duration.ofMinutes(1));
            shortLived.put(MetricCode.MET_01, filter(), SAMPLE);

            clock.advance(Duration.ofSeconds(61));

            assertThat(shortLived.get(MetricCode.MET_01, filter())).isEmpty();
        }
    }

    @Nested
    @DisplayName("键与一致性")
    class Keys {

        @Test
        @DisplayName("键含口径版本，口径升级后旧键不再命中")
        void keyContainsCalculatorVersion() {
            String key = MetricCacheService.keyOf(MetricCode.MET_01, filter());

            assertThat(key).contains(MetricCalculator.CALCULATOR_VERSION);
            assertThat(key).contains("MET-01");
        }

        @Test
        @DisplayName("不同筛选条件不同键，互不覆盖")
        void differentFiltersDifferentKeys() {
            MetricFilter other = new MetricFilter(FROM, TO, "浙江", null, null, null, null);

            service.put(MetricCode.MET_01, filter(), SAMPLE);

            assertThat(service.get(MetricCode.MET_01, other)).isEmpty();
            assertThat(service.get(MetricCode.MET_01, filter())).isPresent();
        }

        @Test
        @DisplayName("命中与未命中结果一致，且未命中只回源一次")
        void hitAndMissAgree() {
            AtomicInteger loads = new AtomicInteger();
            MetricValue first = service.getOrLoad(MetricCode.MET_01, filter(), () -> {
                loads.incrementAndGet();
                return SAMPLE;
            });
            MetricValue second = service.getOrLoad(MetricCode.MET_01, filter(), () -> {
                loads.incrementAndGet();
                return SAMPLE;
            });

            assertThat(loads).hasValue(1);
            assertThat(second).isEqualTo(first);
        }
    }

    @Nested
    @DisplayName("导入后失效")
    class Invalidation {

        @Test
        @DisplayName("按前缀批量失效：两个指标一次清掉，且用的是前缀而不是全量清空")
        void evictsByPrefix() {
            service.put(MetricCode.MET_01, filter(), SAMPLE);
            service.put(MetricCode.MET_02, filter(), SAMPLE);

            int evicted = service.invalidateAll();

            assertThat(evicted).isEqualTo(2);
            assertThat(cache.lastEvictedPrefix()).isEqualTo(MetricCacheService.KEY_PREFIX);
            assertThat(service.get(MetricCode.MET_01, filter())).isEmpty();
        }

        @Test
        @DisplayName("失效只影响指标缓存前缀，不动其他键")
        void keepsForeignKeys() {
            cache.put("session:abc", SAMPLE, Duration.ofMinutes(10));
            service.put(MetricCode.MET_01, filter(), SAMPLE);

            service.invalidateAll();

            assertThat(cache.get("session:abc")).isPresent();
        }
    }

    @Nested
    @DisplayName("入口守卫")
    class Guards {

        @Test
        @DisplayName("编码或筛选条件为空时拒绝")
        void rejectsNullArguments() {
            assertThatThrownBy(() -> service.get(null, filter()))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.get(MetricCode.MET_01, null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("TTL 非正时端口拒绝（没有 TTL 的缓存会长期返回旧值）")
        void rejectsNonPositiveTtl() {
            assertThatThrownBy(() -> cache.put("metric:x", SAMPLE, Duration.ZERO))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    /** 可拨动的时钟：TTL 与退避用例都靠它，不 sleep。 */
    private static final class MutableClock extends Clock {

        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
