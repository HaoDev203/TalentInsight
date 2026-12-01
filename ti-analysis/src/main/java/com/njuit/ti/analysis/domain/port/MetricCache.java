package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.metric.MetricValue;

import java.time.Duration;
import java.util.Optional;

/**
 * 指标缓存端口（plan 4.4「看板结果缓存（TTL 10 分钟）」）。
 *
 * <p><b>为什么是端口而不是直接用 {@code RedisTemplate}：</b>应用层只关心「取 / 放 / 按前缀失效」
 * 三件事；把 Redis API 引进来会让单元测试必须起一个 Redis，而缓存的正确性（TTL、键、一致性）
 * 与「是不是 Redis」无关。实现落在 {@code infra}，测试用内存替身。
 *
 * <p><b>不提供 {@code keys *}</b>：失效必须是按前缀的批量删（{@code SCAN} + {@code DEL} 或
 * Redis 的按前缀删除），{@code KEYS} 在大 key 空间会阻塞实例——这是 3.3.14 判据明写的约束，
 * 故端口只暴露 {@link #evictByPrefix}。
 *
 * <p>对应 tasks 3.3.13 / 3.3.14。
 */
public interface MetricCache {

    /**
     * 读缓存。
     *
     * @param key 完整键（含口径版本，见 {@code MetricCacheService#keyOf}）
     * @return 命中时返回值；未命中或已过期返回空
     */
    Optional<MetricValue> get(String key);

    /**
     * 写缓存。
     *
     * @param ttl 存活时间，必须为正——没有 TTL 的缓存会在口径变更后长期返回旧值
     */
    void put(String key, MetricValue value, Duration ttl);

    /**
     * 按前缀批量失效。
     *
     * @return 实际删除的条目数
     */
    int evictByPrefix(String prefix);
}
