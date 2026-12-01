package com.njuit.ti.analysis.infra.job;

import com.njuit.ti.analysis.domain.port.JobLock;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** {@link JobLock} 的测试替身：可编排抢锁结果，并记录 TTL 与释放次数。 */
final class FakeJobLock implements JobLock {

    private final Deque<Boolean> results = new ArrayDeque<>();
    private final List<Duration> ttls = new ArrayList<>();
    private final List<String> unlocks = new ArrayList<>();

    FakeJobLock() {
        results.add(true);
    }

    FakeJobLock then(boolean... outcomes) {
        for (boolean outcome : outcomes) {
            results.add(outcome);
        }
        return this;
    }

    @Override
    public boolean tryLock(String lockKey, Duration ttl) {
        ttls.add(ttl);
        return results.isEmpty() ? true : results.removeFirst();
    }

    @Override
    public void unlock(String lockKey) {
        unlocks.add(lockKey);
    }

    List<Duration> ttls() {
        return List.copyOf(ttls);
    }

    List<String> unlocks() {
        return List.copyOf(unlocks);
    }
}
