package com.njuit.ti.common.task;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 5.5.4 任务注册表：提交不阻塞、状态可观测、失败显式、拒绝不退化、结果只在成功时可取。
 *
 * <p><b>全部用闩锁断言，不用 {@code Thread.sleep} 计时</b>：sleep 式断言在慢机上绿、在快机上红，
 * 或者在两种机器上都绿——因为它其实什么都没验证。
 */
@DisplayName("5.5.4 AI 任务注册表（plan 5.3.1 · D-38）")
class AiTaskRegistryTest {

    private static AiTaskRegistry registry(int pool, int queue) {
        return new AiTaskRegistry(pool, queue, Duration.ofMinutes(10), Clock.systemDefaultZone());
    }

    /** 等任务到终态；只用于「等异步完成」，不断言耗时。 */
    private static AiTaskSnapshot awaitTerminal(AiTaskRegistry registry, String taskId) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            Optional<AiTaskSnapshot> snapshot = registry.snapshot(taskId);
            if (snapshot.isPresent() && snapshot.get().status().isTerminal()) {
                return snapshot.get();
            }
            Thread.onSpinWait();
        }
        throw new AssertionError("任务未在 5 秒内到达终态：" + taskId);
    }

    @Test
    @DisplayName("提交立刻返回：工作体还挂着闩锁时，submit 已经返回了 taskId")
    void submitDoesNotBlock() throws Exception {
        try (AiTaskRegistry registry = registry(1, 2)) {
            CountDownLatch started = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);

            String taskId = registry.submit("CURRICULUM_GAP", progress -> {
                started.countDown();
                release.await(5, TimeUnit.SECONDS);
                progress.total(1);
                progress.advance(true);
                return "ok";
            });

            assertThat(taskId).isNotBlank();
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            // 此刻工作体仍卡在 release 上，submit 早已返回——这才是「异步」的证据
            assertThat(registry.snapshot(taskId)).isPresent();

            release.countDown();
            assertThat(awaitTerminal(registry, taskId).status()).isEqualTo(AiTaskStatus.SUCCESS);
            assertThat(registry.result(taskId)).contains("ok");
        }
    }

    @Test
    @DisplayName("进度可观测：total=2 时完成 1 项，progress 为 0.5；完成后为 1.0")
    void progressIsObservable() throws Exception {
        try (AiTaskRegistry registry = registry(1, 2)) {
            CountDownLatch half = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);

            String taskId = registry.submit("EXTRACT", progress -> {
                progress.total(2);
                progress.advance(true);
                half.countDown();
                release.await(5, TimeUnit.SECONDS);
                progress.advance(false);
                progress.failReason("第 2 条解析失败");
                return "done";
            });

            assertThat(half.await(5, TimeUnit.SECONDS)).isTrue();
            AiTaskSnapshot running = registry.snapshot(taskId).orElseThrow();
            assertThat(running.total()).isEqualTo(2);
            assertThat(running.success()).isEqualTo(1);
            assertThat(running.progress()).isEqualTo(0.5);

            release.countDown();
            AiTaskSnapshot done = awaitTerminal(registry, taskId);
            assertThat(done.success()).isEqualTo(1);
            assertThat(done.failed()).isEqualTo(1);
            assertThat(done.progress()).isEqualTo(1.0);
            assertThat(done.reason()).isEqualTo("第 2 条解析失败");
        }
    }

    @Test
    @DisplayName("工作体抛异常：任务失败、原因是异常原文，不换成「执行失败」")
    void failureKeepsOriginalReason() {
        try (AiTaskRegistry registry = registry(1, 2)) {
            String taskId = registry.submit("CURRICULUM_GAP", progress -> {
                throw new IllegalStateException("未配置 ti.llm.model");
            });

            AiTaskSnapshot failed = awaitTerminal(registry, taskId);
            assertThat(failed.status()).isEqualTo(AiTaskStatus.FAILED);
            assertThat(failed.reason()).contains("IllegalStateException").contains("ti.llm.model");
            assertThat(registry.result(taskId)).isEmpty();
        }
    }

    @Test
    @DisplayName("结果只在终态成功时可取：运行中与失败都返回空")
    void resultOnlyWhenSuccess() {
        try (AiTaskRegistry registry = registry(1, 2)) {
            CountDownLatch release = new CountDownLatch(1);
            String taskId = registry.submit("CURRICULUM_GAP", progress -> {
                release.await(5, TimeUnit.SECONDS);
                return "结论";
            });

            assertThat(registry.result(taskId)).isEmpty(); // 运行中
            release.countDown();
            awaitTerminal(registry, taskId);
            assertThat(registry.result(taskId)).contains("结论");
        }
    }

    @Test
    @DisplayName("队列满：显式拒绝，不用 CallerRuns 让提交线程自己跑")
    void queueFullRejects() {
        // 1 线程 + 1 队列位：第 3 个必然被拒
        try (AiTaskRegistry registry = registry(1, 1)) {
            CountDownLatch release = new CountDownLatch(1);
            try {
                registry.submit("EXTRACT", progress -> {
                    release.await(10, TimeUnit.SECONDS);
                    return "a";
                });
                registry.submit("EXTRACT", progress -> {
                    release.await(10, TimeUnit.SECONDS);
                    return "b";
                });

                long start = System.nanoTime();
                assertThatThrownBy(() -> registry.submit("EXTRACT", progress -> "c"))
                        .isInstanceOf(TaskQueueFullException.class)
                        .hasMessageContaining("排队已满");
                // 拒绝是立刻发生的：若退化成 CallerRuns，这里会等掉 10 秒
                assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(1));
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    @DisplayName("终态超过保留时长即回收：查询返回空，界面据此提示「任务已失效」")
    void terminalTaskExpires() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-03T00:00:00Z"));
        try (AiTaskRegistry registry = new AiTaskRegistry(1, 2, Duration.ofMinutes(10), clock)) {
            String taskId = registry.submit("CURRICULUM_GAP", progress -> "x");
            awaitTerminal(registry, taskId);

            clock.plus(Duration.ofMinutes(11));
            assertThat(registry.snapshot(taskId)).isEmpty();
            assertThat(registry.result(taskId)).isEmpty();
        }
    }

    @Test
    @DisplayName("用量埋点的任务号：任务线程内可见，成功与失败都带号，复用线程不带旧号")
    void taskIdIsScopedToWorkerThread() {
        // 1 线程 = 三个任务必然复用同一线程，这正是「finally 漏 clear」会暴露的场景
        try (AiTaskRegistry registry = registry(1, 2)) {
            List<String[]> seen = new CopyOnWriteArrayList<>();

            String first = registry.submit("CURRICULUM_GAP", progress -> {
                seen.add(new String[]{"first", AiTaskContext.current()});
                return "a";
            });
            awaitTerminal(registry, first);

            // 失败路径同样要带号：降级记录（如 ConnectException）正是最需要任务号的那类行
            String failing = registry.submit("CURRICULUM_GAP", progress -> {
                seen.add(new String[]{"failing", AiTaskContext.current()});
                throw new IllegalStateException("模型调用失败");
            });
            awaitTerminal(registry, failing);

            String second = registry.submit("EXTRACT", progress -> {
                seen.add(new String[]{"second", AiTaskContext.current()});
                return "b";
            });
            awaitTerminal(registry, second);

            assertThat(seen).hasSize(3);
            assertThat(seen.get(0)[1]).isEqualTo(first);
            assertThat(seen.get(1)[1]).isEqualTo(failing);
            // 若 finally 只清 TraceContext 不清 AiTaskContext，这里会读到 failing 的号
            assertThat(seen.get(2)[1]).isEqualTo(second);
        }
    }

    /** 可推进的时钟：验证回收不必真等 10 分钟。 */
    private static final class MutableClock extends Clock {

        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        private void plus(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
