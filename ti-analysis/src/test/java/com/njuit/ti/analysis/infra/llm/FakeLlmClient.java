package com.njuit.ti.analysis.infra.llm;

import com.njuit.ti.common.infra.llm.ExtractResult;
import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmRequest;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 共享 {@link LlmClient} 的测试替身（Phase 3 期间放在测试源集，5.5.3 的生产 Fake 在 ti-common）。
 * 记录每次调用的模板号，便于断言「抽取走 T-01 模板」。
 *
 * <p><b>为什么需要闩锁（{@link #gate()}）</b>：4.4.13 要证明「提交端点不等模型」，
 * 而「跑得快」不能当证据——Fake 立刻返回时，同步实现也是 3 毫秒。把模型调用卡在闩锁上、
 * 提交仍然返回任务号，才是结构证明：若是同步实现，HTTP 线程会一起卡住，用例挂到超时。
 * 默认不加闩锁，既有用例行为不变。
 *
 * <p>模板号容器用 {@link CopyOnWriteArrayList}：闩锁场景下调用发生在任务线程池里，
 * 与测试线程的读取并发。
 */
public final class FakeLlmClient implements LlmClient {

    private final List<String> templateIds = new CopyOnWriteArrayList<>();
    private volatile ExtractResult next = ExtractResult.unavailable("未配置 Fake 返回值");
    private volatile CountDownLatch gate;

    public FakeLlmClient returning(String json) {
        next = ExtractResult.ok(json);
        return this;
    }

    public FakeLlmClient failing(String reason) {
        next = ExtractResult.unavailable(reason);
        return this;
    }

    /**
     * 让之后的调用阻塞在闩锁上，直到 {@link #release()}。
     *
     * @return this（链式）
     */
    public FakeLlmClient gate() {
        gate = new CountDownLatch(1);
        return this;
    }

    /** 放行闩锁上等待的调用；未加闩锁时什么也不做。 */
    public void release() {
        CountDownLatch current = gate;
        if (current != null) {
            current.countDown();
        }
    }

    /** 撤掉闩锁并复位返回值，供 {@code @AfterEach} 清理，避免状态漏到下一个用例。 */
    public void reset() {
        release();
        gate = null;
        next = ExtractResult.unavailable("未配置 Fake 返回值");
    }

    @Override
    public ExtractResult call(LlmRequest request) {
        CountDownLatch current = gate;
        if (current != null) {
            try {
                if (!current.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("闩锁等待超时（10 秒）：调用方没有释放");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("闩锁等待被中断", e);
            }
        }
        templateIds.add(request.templateId());
        return next;
    }

    public List<String> templateIds() {
        return List.copyOf(templateIds);
    }

    public int callCount() {
        return templateIds.size();
    }
}
