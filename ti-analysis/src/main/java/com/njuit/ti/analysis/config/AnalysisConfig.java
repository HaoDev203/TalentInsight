package com.njuit.ti.analysis.config;

import com.njuit.ti.analysis.application.CurriculumGapAnalyzer;
import com.njuit.ti.analysis.application.DistributionSummaryService;
import com.njuit.ti.analysis.application.ExtractWriteBackService;
import com.njuit.ti.analysis.application.MetricCacheService;
import com.njuit.ti.analysis.application.MonthlyDemandRebuildService;
import com.njuit.ti.analysis.application.ShortageService;
import com.njuit.ti.analysis.application.SkillExtractService;
import com.njuit.ti.analysis.domain.gap.CurriculumGapResult;
import com.njuit.ti.analysis.domain.metric.MetricValue;
import com.njuit.ti.analysis.domain.port.CourseCoverageReader;
import com.njuit.ti.analysis.domain.port.CurriculumGapCache;
import com.njuit.ti.analysis.domain.port.DemandTagSource;
import com.njuit.ti.analysis.domain.port.JobLock;
import com.njuit.ti.analysis.domain.port.MetricCache;
import com.njuit.ti.analysis.domain.port.PostTagWriter;
import com.njuit.ti.analysis.domain.port.ShortageSource;
import com.njuit.ti.analysis.domain.port.SkillExtractStateWriter;
import com.njuit.ti.analysis.domain.repository.MetricQueryRepository;
import com.njuit.ti.analysis.domain.repository.MonthlyDemandRepository;
import com.njuit.ti.analysis.domain.repository.MonthlyDemandSource;
import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.mq.MessagePublisher;
import com.njuit.ti.common.mq.RocketMqPublisher;
import com.njuit.ti.common.mq.RocketMqSender;
import com.njuit.ti.common.search.ElasticsearchSearchGateway;
import com.njuit.ti.common.search.MysqlFullTextSearchGateway;
import com.njuit.ti.common.search.SearchGateway;
import com.njuit.ti.common.search.SearchIdRepository;
import com.njuit.ti.analysis.infra.search.SearchSyncJob;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 分析域的容器装配（tasks 5.1.3）。
 *
 * <p>分三类：
 * <ol>
 *   <li><b>基础设施替身</b>：Clock、LLM、两个缓存、任务锁。缓存/锁的 Redis 实现属 5.x，
 *       本期用带 TTL 的 ConcurrentHashMap 降级——端口本来就是抽象，领域层不感知实现。</li>
 *   <li><b>不适合直接 {@code @Service} 的应用服务</b>：多构造器（Spring 无法选构造器）
 *       或带裸 {@code int} 参数者，写成显式 {@code @Bean}，装配关系一眼可见。</li>
 *   <li><b>在测试里必须用 Fake 的那一个</b>：{@link ExtractWriteBackService} 在测试上下文里
 *       要指向 {@code FakeSkillExtractStateWriter}，而 {@code FeignSkillExtractStateWriter} 是
 *       primary 的 Feign bean；若给它加 {@code @Service}，测试按接口注入会命中 Feign 实现，
 *       补抽用例就会真的发 HTTP 请求。生产由本类显式装配，测试由夹具显式装配，互不干扰。</li>
 * </ol>
 *
 */
@Profile("!test")
@Configuration
public class AnalysisConfig {


    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }

    @Bean
    public MetricCache metricCache(Clock clock) {
        return new InMemoryMetricCache(clock);
    }

    @Bean
    public CurriculumGapCache curriculumGapCache(Clock clock) {
        return new InMemoryCurriculumGapCache(clock);
    }

    @Bean
    public JobLock jobLock(Clock clock) {
        return new InMemoryJobLock(clock);
    }

    @Bean
    public MetricCacheService metricCacheService(MetricCache cache) {
        return new MetricCacheService(cache);
    }

    @Bean
    public MonthlyDemandRebuildService monthlyDemandRebuildService(MonthlyDemandSource source,
                                                                    MonthlyDemandRepository repository,
                                                                    Clock clock) {
        return new MonthlyDemandRebuildService(source, repository, clock);
    }

    @Bean
    public CurriculumGapAnalyzer curriculumGapAnalyzer(LlmClient llm,
                                                       DemandTagSource demand,
                                                       CourseCoverageReader coverage,
                                                       CurriculumGapCache cache) {
        return new CurriculumGapAnalyzer(llm, demand, coverage, cache,
                CurriculumGapAnalyzer.DEFAULT_MIN_DEMAND_TAGS);
    }

    @Bean
    public DistributionSummaryService distributionSummaryService(MetricQueryRepository repository) {
        return new DistributionSummaryService(repository);
    }

    @Bean
    public ShortageService shortageService(ShortageSource source) {
        return new ShortageService(source);
    }

    @Bean
    public SkillExtractService skillExtractService(LlmClient llm, PostTagWriter writer) {
        return new SkillExtractService(llm, writer);
    }

    @Bean
    public ExtractWriteBackService extractWriteBackService(SkillExtractStateWriter writer) {
        return new ExtractWriteBackService(writer);
    }

    /** 5.6.2 开发默认检索：MySQL 授权视图 LIKE 降级。 */
    @Bean
    public SearchGateway mysqlSearchGateway(SearchIdRepository repository) {
        return new MysqlFullTextSearchGateway(repository);
    }

    /** 5.6.3 profile=es 时 ES 成为主检索实现；MySQL bean 保留给对账任务。 */
    @Bean
    @Primary
    @Profile("es")
    public SearchGateway elasticsearchSearchGateway(
            @Value("${ti.search.es-url:http://127.0.0.1:9200}") String url,
            @Value("${ti.search.es-index:posts}") String index,
            @Value("${ti.search.es-timeout-ms:3000}") long timeoutMs) {
        return new ElasticsearchSearchGateway(url, index, timeoutMs);
    }

    /** 5.6.7 profile=mq 时 RocketMQ 成为主发布实现；默认 Spring 事件仍可作降级。 */
    @Bean
    @Primary
    @Profile("mq")
    public MessagePublisher rocketMqPublisher(RocketMqSender sender) {
        return new RocketMqPublisher(sender);
    }

    // ------------------------------------------------------------------
    // 内存实现：带 TTL 的 Map，不提供 KEYS * 式全量扫描（3.3.14 判据）
    // ------------------------------------------------------------------

    private record Entry<T>(T value, Instant expiresAt) {
        private boolean expired(Instant now) {
            return !now.isBefore(expiresAt);
        }
    }

    private static final class InMemoryMetricCache implements MetricCache {

        private final Clock clock;
        private final Map<String, Entry<MetricValue>> entries = new ConcurrentHashMap<>();

        private InMemoryMetricCache(Clock clock) {
            this.clock = clock;
        }

        @Override
        public Optional<MetricValue> get(String key) {
            Entry<MetricValue> entry = entries.get(key);
            if (entry == null) {
                return Optional.empty();
            }
            if (entry.expired(clock.instant())) {
                entries.remove(key, entry);
                return Optional.empty();
            }
            return Optional.of(entry.value());
        }

        @Override
        public void put(String key, MetricValue value, Duration ttl) {
            requireTtl(ttl);
            entries.put(key, new Entry<>(value, clock.instant().plus(ttl)));
        }

        @Override
        public int evictByPrefix(String prefix) {
            int removed = 0;
            for (String key : entries.keySet()) {
                if (key.startsWith(prefix) && entries.remove(key) != null) {
                    removed++;
                }
            }
            return removed;
        }
    }

    private static final class InMemoryCurriculumGapCache implements CurriculumGapCache {

        private final Clock clock;
        private final Map<String, Entry<CurriculumGapResult>> entries = new ConcurrentHashMap<>();

        private InMemoryCurriculumGapCache(Clock clock) {
            this.clock = clock;
        }

        @Override
        public Optional<CurriculumGapResult> get(String key) {
            Entry<CurriculumGapResult> entry = entries.get(key);
            if (entry == null) {
                return Optional.empty();
            }
            if (entry.expired(clock.instant())) {
                entries.remove(key, entry);
                return Optional.empty();
            }
            return Optional.of(entry.value());
        }

        @Override
        public void put(String key, CurriculumGapResult value, Duration ttl) {
            requireTtl(ttl);
            entries.put(key, new Entry<>(value, clock.instant().plus(ttl)));
        }
    }

    /** 单进程互斥：无续期、无跨进程语义，5.x 换 Redis 实现时只需替换本 Bean。 */
    private static final class InMemoryJobLock implements JobLock {

        private final Clock clock;
        private final Map<String, Instant> locks = new ConcurrentHashMap<>();

        private InMemoryJobLock(Clock clock) {
            this.clock = clock;
        }

        @Override
        public boolean tryLock(String lockKey, Duration ttl) {
            requireTtl(ttl);
            Instant now = clock.instant();
            Instant expiresAt = now.plus(ttl);
            boolean[] acquired = {false};
            locks.compute(lockKey, (key, old) -> {
                if (old == null || old.isBefore(now)) {
                    acquired[0] = true;
                    return expiresAt;
                }
                acquired[0] = false;
                return old;
            });
            return acquired[0];
        }

        @Override
        public void unlock(String lockKey) {
            locks.remove(lockKey);
        }
    }

    private static void requireTtl(Duration ttl) {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("缓存/锁的 TTL 必须为正：" + ttl);
        }
    }
}
