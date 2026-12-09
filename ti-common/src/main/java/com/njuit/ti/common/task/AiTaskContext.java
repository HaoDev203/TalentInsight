package com.njuit.ti.common.task;

/**
 * 当前线程正在执行的 AI 任务号（tasks 5.5.8；用于用量记录的排障线索）。
 *
 * <p><b>为什么需要它。</b>{@code HttpLlmClient} 埋点时要写 {@code ai_call_log.task_id}，
 * 但客户端不认识 {@code AiTaskRegistry}——直接依赖会让 ti-common 的 LLM 子包反过来依赖任务子包，
 * 而这两块本该互不相识。用一个 ThreadLocal 把「当前任务号」透传下去，两边都不用知道对方。
 *
 * <p><b>只在任务线程里设置。</b>{@link AiTaskRegistry} 在任务开始前 {@code put}、结束时
 * {@code clear}（与 {@code TraceContext} 同一位置）。同步调用、定时任务没有任务号，
 * {@link #current()} 返回 null——这是正常状态，不是缺失。
 *
 * <p><b>线程池必须清理</b>：任务线程是复用的，不清理会把上一个任务号带到下一个任务上，
 * 表现为「这条用量记录关联了一个毫不相干的任务」，比没有任务号难查得多。
 */
public final class AiTaskContext {

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private AiTaskContext() {
    }

    /** 设置当前线程的任务号；传 null 等价于清理。 */
    public static void put(String taskId) {
        if (taskId == null || taskId.isBlank()) {
            CURRENT.remove();
        } else {
            CURRENT.set(taskId);
        }
    }

    /** @return 当前线程的任务号；不在任务线程中时为 null */
    public static String current() {
        return CURRENT.get();
    }

    /** 任务结束时必须调用，避免复用线程把旧任务号带下去。 */
    public static void clear() {
        CURRENT.remove();
    }
}
