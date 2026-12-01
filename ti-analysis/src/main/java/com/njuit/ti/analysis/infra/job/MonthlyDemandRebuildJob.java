package com.njuit.ti.analysis.infra.job;

import com.njuit.ti.analysis.application.MonthlyDemandRebuildService;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.port.JobLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 月度需求重算 Job（tasks 3.3.18；SCN-03、REQ-10、plan 4.4、TR-07）。
 *
 * <p><b>本类是执行逻辑，不是调度注册</b>：XXL-Job 注解、执行器配置与依赖统一由 5.7.1
 * 的 {@code XxlJobConfig} 落地，避免同一个第三方依赖在 Phase 3 与 Phase 5 各引一次、
 * 各配一个版本。注册时只需一行薄壳调用 {@link #execute()} 并读 {@link JobResult}；
 * cron 用 {@link #CRON} 常量，不让调度台再抄一遍字符串。
 *
 * <p>四条边界：
 * <ol>
 *   <li>窗口固定为「当前月 + 前 23 个月」= 24 个连续自然月（E-06）；</li>
 *   <li>抢不到锁就返回 {@link Status#ALREADY_RUNNING}，<b>不排队、不等待</b>——
 *       排队会让两个调度周期的执行叠在一起，后者覆盖前者且看不出谁赢；</li>
 *   <li>TTL 显式且大于超时阈值，进程崩溃后锁会自动过期（防死锁）；</li>
 *   <li>超时只打 WARN 并把信号写进结果，<b>不自动切换成增量重算</b>（TR-07 是人类决策点）。</li>
 * </ol>
 *
 * <p>未预期的异常不被吞：锁在 {@code finally} 释放后异常继续上抛，由调度框架标记任务失败。
 * 业务侧的「某月失败」已由 {@link MonthlyDemandRebuildService.RebuildResult} 显式承载。
 */
public final class MonthlyDemandRebuildJob {

    private static final Logger log = LoggerFactory.getLogger(MonthlyDemandRebuildJob.class);

    /** XXL-Job cron（秒 分 时 日 月 周）：每日 02:00。 */
    public static final String CRON = "0 0 2 * * ?";
    public static final String LOCK_KEY = "analysis:monthly-demand:rebuild";
    public static final int MONTH_COUNT = 24;
    public static final Duration SLOW_THRESHOLD = Duration.ofMinutes(10);
    /** 30 分钟：大于 10 分钟的切换信号，留出人工处置窗口，同时不会长时间锁死。 */
    public static final Duration LOCK_TTL = Duration.ofMinutes(30);

    private final MonthlyDemandRebuildService service;
    private final JobLock lock;
    private final Clock clock;
    private final Clock timer;

    public MonthlyDemandRebuildJob(MonthlyDemandRebuildService service, JobLock lock, Clock clock) {
        this(service, lock, clock, clock);
    }

    public MonthlyDemandRebuildJob(MonthlyDemandRebuildService service, JobLock lock,
                                   Clock clock, Clock timer) {
        this.service = Objects.requireNonNull(service, "重算服务不能为空");
        this.lock = Objects.requireNonNull(lock, "任务锁不能为空");
        this.clock = Objects.requireNonNull(clock, "时钟不能为空");
        this.timer = Objects.requireNonNull(timer, "计时时钟不能为空");
    }

    /** 执行一次重算；返回给调度台的薄壳据此记日志。 */
    public JobResult execute() {
        if (!lock.tryLock(LOCK_KEY, LOCK_TTL)) {
            log.info("月度需求重算跳过：任务已在运行，lock={}", LOCK_KEY);
            return new JobResult(Status.ALREADY_RUNNING, Duration.ZERO, null,
                    "任务已运行，本次不排队", false);
        }
        try {
            Instant start = timer.instant();
            List<MonthPeriod> months = recentMonths();
            MonthlyDemandRebuildService.RebuildResult rebuilt = service.rebuild(months);
            Duration elapsed = Duration.between(start, timer.instant());
            boolean overThreshold = elapsed.compareTo(SLOW_THRESHOLD) > 0;
            if (overThreshold) {
                // 只报警，不改策略：是否转增量重算是 TR-07 登记的人类决策点。
                log.warn("月度需求重算耗时超过 {}：elapsed={} months={}；按 TR-07 需评估切换增量重算",
                        SLOW_THRESHOLD, elapsed, months.size());
            }
            Status status = rebuilt.allSucceeded() ? Status.COMPLETED : Status.COMPLETED_WITH_FAILURE;
            return new JobResult(status, elapsed, rebuilt,
                    status == Status.COMPLETED ? null : "部分月份重算失败，详见 result.months", overThreshold);
        } finally {
            // 只有拿到锁的一侧释放；没抢到锁的分支在上面直接返回，不会删别人的锁。
            lock.unlock(LOCK_KEY);
        }
    }

    /** 当前月往前推 23 个月，按时间升序（先旧后新）。 */
    private List<MonthPeriod> recentMonths() {
        YearMonth current = YearMonth.now(clock);
        List<MonthPeriod> months = new ArrayList<>(MONTH_COUNT);
        for (int i = MONTH_COUNT - 1; i >= 0; i--) {
            YearMonth month = current.minusMonths(i);
            months.add(MonthPeriod.of(month.getYear(), month.getMonthValue()));
        }
        return months;
    }

    public enum Status {
        COMPLETED,
        COMPLETED_WITH_FAILURE,
        ALREADY_RUNNING
    }

    /**
     * 执行结果。{@code rebuild} 仅在 {@link Status#ALREADY_RUNNING} 时为 {@code null}
     * （没执行就没有结果，不用空结果冒充成功）；{@code reason} 仅在失败/拒绝时有值。
     */
    public record JobResult(Status status, Duration elapsed,
                            MonthlyDemandRebuildService.RebuildResult rebuild,
                            String reason, boolean overThreshold) {
    }
}
