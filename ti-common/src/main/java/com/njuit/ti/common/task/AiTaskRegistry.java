package com.njuit.ti.common.task;

import com.njuit.ti.common.trace.TraceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;

/**
 * AI 任务注册表（tasks 5.5.4/5.5.5；plan 5.3.1、D-38）。
 *
 * <p><b>为什么必须有它</b>：网关 {@code httpclient.response-timeout} 是 10 秒，
 * 而一次模型调用经常更久。同步端点只会得到 504，前端连原因都看不到。
 * 所以提交请求只做「登记 + 丢进线程池」，立刻返回任务号；进度与结果另查。
 *
 * <p><b>为什么状态放内存</b>（D-38 的明确取舍）：零 DDL、零授权变更，
 * 换来的代价是**服务重启即失效、只支持单实例**。这两条不是「以后再说」的隐患，
 * 而是本期契约的一部分：失效时 {@link #snapshot} 返回空，接口层翻成
 * 「任务已失效，请重新发起」。将来要多实例，只换这里的存储实现。
 *
 * <p><b>线程池参数固定且不放大</b>：核心与最大都取 {@code poolSize}（默认 2）。
 * 模型调用是外网慢请求，并发越高越容易一起撞到对端的限流；队列给 20，
 * 满了用 {@link ThreadPoolExecutor.AbortPolicy} 明确拒绝，不做无界排队——
 * 无界队列的表现是「点了没反应」，比「排队已满」更难解释。
 */
public final class AiTaskRegistry implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(AiTaskRegistry.class);

    /** 默认终态保留时长：够用户从别的页面回来看到结果，又不至于把内存当日志用。 */
    public static final Duration DEFAULT_RETENTION = Duration.ofMinutes(10);

    private final Map<String, Entry> tasks = new ConcurrentHashMap<>();
    private final ThreadPoolExecutor executor;
    private final Duration retention;
    private final Clock clock;

    public AiTaskRegistry(int poolSize, int queueCapacity) {
        this(poolSize, queueCapacity, DEFAULT_RETENTION, Clock.systemDefaultZone());
    }

    public AiTaskRegistry(int poolSize, int queueCapacity, Duration retention) {
        this(poolSize, queueCapacity, retention, Clock.systemDefaultZone());
    }

    public AiTaskRegistry(int poolSize, int queueCapacity, Duration retention, Clock clock) {
        if (poolSize <= 0) {
            throw new IllegalArgumentException("线程数必须为正：" + poolSize);
        }
        if (queueCapacity <= 0) {
            throw new IllegalArgumentException("队列容量必须为正：" + queueCapacity);
        }
        this.retention = Objects.requireNonNull(retention, "保留时长不能为空");
        if (retention.isNegative() || retention.isZero()) {
            throw new IllegalArgumentException("保留时长必须为正：" + retention);
        }
        this.clock = Objects.requireNonNull(clock, "时钟不能为空");
        this.executor = new ThreadPoolExecutor(
                poolSize, poolSize, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(queueCapacity),
                threadFactory(), new ThreadPoolExecutor.AbortPolicy());
    }

    /**
     * 登记并提交一个任务，立刻返回任务号。
     *
     * <p>本方法**不做任何业务计算**：耗时工作全在 {@code work} 里。
     * 一旦这里出现一次取数或模型调用，提交请求就会变慢，异步就白做了。
     *
     * @throws TaskQueueFullException 队列已满；调用方应转 409，而不是等
     */
    public String submit(String kind, AiTaskWork work) {
        if (kind == null || kind.isBlank()) {
            throw new IllegalArgumentException("任务类型不能为空");
        }
        Objects.requireNonNull(work, "任务工作体不能为空");

        String taskId = UUID.randomUUID().toString();
        Instant now = clock.instant();
        tasks.put(taskId, new Entry(AiTaskSnapshot.queued(taskId, kind, now)));
        try {
            executor.execute(() -> run(taskId, work));
        } catch (RejectedExecutionException e) {
            tasks.remove(taskId);
            throw new TaskQueueFullException(
                    "任务排队已满（队列上限 " + executor.getQueue().remainingCapacity()
                            + " 已用尽），请稍后再试");
        }
        return taskId;
    }

    /** 查询状态；任务不存在、已回收或服务重启过，返回空。 */
    public Optional<AiTaskSnapshot> snapshot(String taskId) {
        Entry entry = tasks.get(taskId);
        if (entry == null) {
            return Optional.empty();
        }
        AiTaskSnapshot snapshot = entry.snapshot.get();
        if (snapshot.status().isTerminal() && expired(snapshot)) {
            tasks.remove(taskId, entry);
            return Optional.empty();
        }
        return Optional.of(snapshot);
    }

    /** 取结果：**只有终态成功**才有值；失败、运行中、已回收一律为空。 */
    public Optional<Object> result(String taskId) {
        Entry entry = tasks.get(taskId);
        if (entry == null) {
            return Optional.empty();
        }
        AiTaskSnapshot snapshot = entry.snapshot.get();
        if (snapshot.status() != AiTaskStatus.SUCCESS) {
            return Optional.empty();
        }
        if (expired(snapshot)) {
            tasks.remove(taskId, entry);
            return Optional.empty();
        }
        return Optional.ofNullable(entry.result);
    }

    private void run(String taskId, AiTaskWork work) {
        // 线程池线程不继承请求线程的 MDC：不补这一句，任务内的模型调用日志会缺 traceId，
        // 排查「这次分析为什么失败」时正好断在起点。沿用调用方 traceId 才能把
        // 「提交请求」与「后台执行」两段日志串起来。
        String traceId = TraceContext.current();
        TraceContext.put(traceId == null || traceId.isBlank()
                ? TraceContext.getOrCreate() : traceId);
        // 任务号同理：用量记录要写 ai_call_log.task_id，但 LLM 客户端不认识本类，
        // 只能靠 ThreadLocal 透传（见 AiTaskContext 的类注释）。
        AiTaskContext.put(taskId);
        update(taskId, s -> s.withStatus(AiTaskStatus.RUNNING, clock.instant()));
        try {
            Object result = work.run(new TaskProgress(taskId));
            Entry entry = tasks.get(taskId);
            if (entry == null) {
                return; // 已被回收：不写回，避免把过期任务救活
            }
            entry.result = result;
            update(taskId, s -> s.withStatus(AiTaskStatus.SUCCESS, clock.instant()));
        } catch (Exception e) {
            // 显式失败：原因用异常原文，日志留堆栈。不吞、不换成「执行失败」。
            log.error("AI 任务执行失败 taskId={} kind={}", taskId, kindOf(taskId), e);
            String reason = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : "：" + e.getMessage());
            update(taskId, s -> s.failed(reason, clock.instant()));
        } finally {
            // 两条必须一起清：线程池线程是复用的，漏一个是「上一条用量挂到无关任务上」
            // 或「日志串错 traceId」，都比缺值难查。
            AiTaskContext.clear();
            TraceContext.clear();
        }
    }

    private String kindOf(String taskId) {
        Entry entry = tasks.get(taskId);
        return entry == null ? "?" : entry.snapshot.get().kind();
    }

    private void update(String taskId, UnaryOperator<AiTaskSnapshot> change) {
        Entry entry = tasks.get(taskId);
        if (entry == null) {
            return;
        }
        entry.snapshot.updateAndGet(change);
    }

    private boolean expired(AiTaskSnapshot snapshot) {
        return snapshot.updatedAt().plus(retention).isBefore(clock.instant());
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }

    private static ThreadFactory threadFactory() {
        AtomicInteger seq = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, "ai-task-" + seq.incrementAndGet());
            thread.setDaemon(true); // 不阻止 JVM 退出
            return thread;
        };
    }

    /** 一次任务的可变槽位：快照用 CAS 整体替换，结果单独存（只有成功时才有值）。 */
    private static final class Entry {
        private final AtomicReference<AiTaskSnapshot> snapshot;
        private volatile Object result;

        private Entry(AiTaskSnapshot initial) {
            this.snapshot = new AtomicReference<>(initial);
        }
    }

    private final class TaskProgress implements AiTaskProgress {

        private final String taskId;

        private TaskProgress(String taskId) {
            this.taskId = taskId;
        }

        @Override
        public void total(int total) {
            update(taskId, s -> s.withTotal(total, clock.instant()));
        }

        @Override
        public void advance(boolean ok) {
            update(taskId, s -> s.advance(ok, null, clock.instant()));
        }

        @Override
        public void failReason(String reason) {
            if (reason == null || reason.isBlank()) {
                return;
            }
            update(taskId, s -> s.withReason(reason, clock.instant()));
        }
    }
}
