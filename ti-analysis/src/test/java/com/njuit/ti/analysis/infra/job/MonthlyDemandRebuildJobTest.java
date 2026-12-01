package com.njuit.ti.analysis.infra.job;

import com.njuit.ti.analysis.application.MonthlyDemandRebuildService;
import com.njuit.ti.analysis.domain.repository.InMemoryMonthlyDemandRepository;
import com.njuit.ti.analysis.domain.repository.InMemoryMonthlyDemandSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 月度重算 Job（tasks 3.3.17；SCN-03、REQ-10、plan 4.4、TR-07）。
 *
 * <p>判据：近 24 个月窗口；重复触发拒绝（不排队）；TTL 必须存在且大于超时阈值；
 * 超时只打 WARN 不自动切策略；无论成功失败都释放锁。
 */
class MonthlyDemandRebuildJobTest {

    private static final Instant NOW = Instant.parse("2026-11-30T02:00:00Z");

    private MutableClock clock;
    private MutableClock timer;
    private InMemoryMonthlyDemandSource source;
    private FakeJobLock lock;
    private MonthlyDemandRebuildJob job;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(NOW);
        timer = new MutableClock(NOW);
        source = new InMemoryMonthlyDemandSource();
        lock = new FakeJobLock();
        MonthlyDemandRebuildService service = new MonthlyDemandRebuildService(
                source, new InMemoryMonthlyDemandRepository(), clock);
        // 计时时钟单独注入：超时用例可以直接推进它，而不污染月份窗口与批次号时钟。
        job = new MonthlyDemandRebuildJob(service, lock, clock, timer);
    }

    @Test
    @DisplayName("调度表达式固定为每日 02:00（XXL-Job cron，秒起）")
    void cronIsDailyAtTwo() {
        assertThat(MonthlyDemandRebuildJob.CRON).isEqualTo("0 0 2 * * ?");
    }

    @Test
    @DisplayName("每次执行重算当前月及之前 23 个月，共 24 个连续自然月")
    void rebuildsRecent24Months() {
        job.execute();

        assertThat(source.loadedMonths()).hasSize(24);
        assertThat(source.loadedMonths().get(0)).isEqualTo("2024-12");
        assertThat(source.loadedMonths().get(23)).isEqualTo("2026-11");
    }

    @Test
    @DisplayName("运行中重复触发：第二次返回「已运行」，且不重复取数")
    void secondTriggerIsRejectedNotQueued() {
        lock.then(false);

        MonthlyDemandRebuildJob.JobResult first = job.execute();
        MonthlyDemandRebuildJob.JobResult second = job.execute();

        assertThat(first.status()).isEqualTo(MonthlyDemandRebuildJob.Status.COMPLETED);
        assertThat(second.status()).isEqualTo(MonthlyDemandRebuildJob.Status.ALREADY_RUNNING);
        assertThat(second.reason()).contains("已运行");
        assertThat(source.loadedMonths()).hasSize(24);
    }

    @Test
    @DisplayName("锁 TTL 为正且大于 10 分钟超时阈值，防进程崩溃后永久锁死")
    void lockHasTtlLongerThanTimeout() {
        job.execute();

        assertThat(lock.ttls()).hasSize(1);
        assertThat(lock.ttls().get(0)).isPositive()
                .isGreaterThan(MonthlyDemandRebuildJob.SLOW_THRESHOLD);
    }

    @Test
    @DisplayName("超过 10 分钟只标记告警信号，不自动切换重算策略")
    void timeoutOnlyRaisesSignal() {
        // 在 Job 的两次取时之间推进：起点仍是 NOW，终点是 NOW+11min。
        timer.advancePerCall(Duration.ofMinutes(11));

        MonthlyDemandRebuildJob.JobResult result = job.execute();

        assertThat(result.overThreshold()).isTrue();
        assertThat(result.status()).isEqualTo(MonthlyDemandRebuildJob.Status.COMPLETED);
        assertThat(source.loadedMonths()).hasSize(24);
    }

    @Test
    @DisplayName("成功执行后释放锁")
    void releasesLockOnSuccess() {
        job.execute();

        assertThat(lock.unlocks()).containsExactly(MonthlyDemandRebuildJob.LOCK_KEY);
    }

    @Test
    @DisplayName("某月失败时仍释放锁，并在结果里保留失败月份原因")
    void releasesLockAndKeepsReasonOnFailure() {
        source.failOn(com.njuit.ti.analysis.domain.metric.MonthPeriod.of(2026, 9));

        MonthlyDemandRebuildJob.JobResult result = job.execute();

        assertThat(result.status()).isEqualTo(MonthlyDemandRebuildJob.Status.COMPLETED_WITH_FAILURE);
        assertThat(result.rebuild().allSucceeded()).isFalse();
        assertThat(result.rebuild().months()).anySatisfy(m ->
                assertThat(m.reason()).contains("2026-09"));
        assertThat(lock.unlocks()).containsExactly(MonthlyDemandRebuildJob.LOCK_KEY);
    }

    /** 可推进的时钟：超时用例不 sleep，只把 instant 前移。 */
    private static final class MutableClock extends Clock {
        private Instant now;
        private Duration advancePerCall = Duration.ZERO;

        private MutableClock(Instant now) {
            this.now = now;
        }

        private void advancePerCall(Duration delta) {
            this.advancePerCall = delta;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            Instant result = now;
            now = now.plus(advancePerCall);
            return result;
        }
    }
}
