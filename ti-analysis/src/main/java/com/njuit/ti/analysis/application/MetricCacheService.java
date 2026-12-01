package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MetricCode;
import com.njuit.ti.analysis.domain.metric.MetricValue;
import com.njuit.ti.analysis.domain.port.MetricCache;
import com.njuit.ti.analysis.domain.repository.MetricFilter;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 看板指标缓存（tasks 3.3.14；SCN-03、REQ-13、AC-56、plan 4.4「看板结果缓存 TTL 10 分钟」）。
 *
 * <p><b>键必须含口径版本。</b>{@code calculatorVersion} 变了（例如 MET-01 的分母口径调整），
 * 旧缓存值就是错的；把它编进键，口径升级后自然全部落到新键，不需要人工清缓存，
 * 也不会出现「升级后仍显示旧数字，重启才好」这类无法复现的问题。
 *
 * <p><b>键也必须含全部筛选维度。</b>只按指标编码做键会让「江苏省」与「浙江省」共用一份缓存——
 * 这是缓存最典型的错法：本地开发永远只筛一个省，看不出问题。
 *
 * <p><b>失效按前缀批量删。</b>导入完成后数据变了，看板必须在下一次调度前反映出来；
 * 端口只提供 {@link MetricCache#evictByPrefix}，不提供 {@code keys *}——后者在大 key 空间阻塞实例，
 * 而「导入后清缓存」恰恰是最频繁触发的路径。
 *
 * <p><b>缓存不改变数值</b>：{@link #getOrLoad} 的回源结果原样返回，不做任何二次加工，
 * 否则「命中」与「未命中」会出现两个数（AC-56 要求同值）。
 *
 * <p><b>TTL 从构造注入</b>：默认 10 分钟（plan 4.4），可由配置覆盖。
 *
 * <p>对应 tasks 3.3.14。
 */
public final class MetricCacheService {

    /** 所有指标缓存键的公共前缀，失效时按它删。 */
    static final String KEY_PREFIX = "metric:";

    /** plan 4.4 的默认 TTL。 */
    public static final Duration DEFAULT_TTL = Duration.ofMinutes(10);

    private final MetricCache cache;
    private final Duration ttl;

    public MetricCacheService(MetricCache cache) {
        this(cache, DEFAULT_TTL);
    }

    /**
     * @param ttl 缓存存活时间，来自配置；必须为正
     */
    public MetricCacheService(MetricCache cache, Duration ttl) {
        this.cache = Objects.requireNonNull(cache, "缓存端口不能为空");
        if (ttl == null || ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("TTL 必须为正：" + ttl);
        }
        this.ttl = ttl;
    }

    /** 当前生效的 TTL，供配置核对。 */
    public Duration ttl() {
        return ttl;
    }

    /**
     * 读缓存。
     *
     * @throws IllegalArgumentException 编码或筛选条件为空
     */
    public Optional<MetricValue> get(MetricCode code, MetricFilter filter) {
        return cache.get(keyOf(code, filter));
    }

    /**
     * 写缓存。
     *
     * @throws IllegalArgumentException 编码或筛选条件为空
     */
    public void put(MetricCode code, MetricFilter filter, MetricValue value) {
        if (value == null) {
            throw new IllegalArgumentException("缓存的指标值不能为空");
        }
        cache.put(keyOf(code, filter), value, ttl);
    }

    /**
     * 命中即返回，未命中回源并写入缓存。
     *
     * @param loader 回源逻辑；其结果原样返回（缓存不改变数值）
     */
    public MetricValue getOrLoad(MetricCode code, MetricFilter filter, Supplier<MetricValue> loader) {
        Optional<MetricValue> hit = get(code, filter);
        if (hit.isPresent()) {
            return hit.get();
        }
        MetricValue loaded = Objects.requireNonNull(loader, "回源逻辑不能为空").get();
        put(code, filter, loaded);
        return loaded;
    }

    /**
     * 导入完成后批量失效全部指标缓存。
     *
     * @return 实际删除的条目数
     */
    public int invalidateAll() {
        return cache.evictByPrefix(KEY_PREFIX);
    }

    /**
     * 缓存键：{@code metric:<指标编码>:<口径版本>:<筛选指纹>}。
     *
     * <p>筛选指纹用稳定文本而不是 {@code Objects.hash}：哈希会碰撞，且值不可读——
     * 线上排查缓存串味时，看键就能知道筛了什么。
     */
    static String keyOf(MetricCode code, MetricFilter filter) {
        if (code == null) {
            throw new IllegalArgumentException("指标编码不能为空");
        }
        if (filter == null) {
            throw new IllegalArgumentException("筛选条件不能为空（时间窗必填）");
        }
        return KEY_PREFIX + code.code()
                + ':' + MetricCalculator.CALCULATOR_VERSION
                + ':' + filter.from().text() + "~" + filter.to().text()
                + '|' + text(filter.province()) + '|' + text(filter.city())
                + '|' + text(filter.enterpriseId()) + '|' + text(filter.stdPositionId())
                + '|' + text(filter.skillTagId());
    }

    private static String text(Object value) {
        return value == null ? "*" : value.toString();
    }
}
