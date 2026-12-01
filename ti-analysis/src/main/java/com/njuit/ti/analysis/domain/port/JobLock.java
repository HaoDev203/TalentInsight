package com.njuit.ti.analysis.domain.port;

import java.time.Duration;

/**
 * 定时任务的互斥锁端口（tasks 3.3.17 / 3.3.18）。
 *
 * <p>只两个方法，刻意不暴露 Redis 类型：Job 的可测部分是「抢不到就退出」「结束必须释放」，
 * 至于锁由 Redis 还是数据库行实现，是 5.x 适配层的事。
 *
 * <p><b>TTL 是入参而不是适配器的默认配置</b>：调用方必须显式声明「多久算卡死」，
 * 适配器若私自给一个很长的默认值，进程崩溃后看板会一直停在旧数据上且无人知晓。
 */
public interface JobLock {

    /**
     * 尝试获取锁；拿不到返回 {@code false}（调用方应直接退出，不排队、不等待）。
     *
     * @param lockKey 锁名，全局唯一
     * @param ttl     锁的自动过期时间；必须为正
     * @return 是否拿到锁
     */
    boolean tryLock(String lockKey, Duration ttl);

    /** 释放自己持有的锁；实现方只能删自己那把锁，不能误删他人的续期锁。 */
    void unlock(String lockKey);
}
