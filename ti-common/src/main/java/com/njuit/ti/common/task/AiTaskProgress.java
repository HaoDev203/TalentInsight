package com.njuit.ti.common.task;

/**
 * 任务进度上报口（tasks 5.5.5；plan 5.3.1）。
 *
 * <p>工作体只用它上报，不认识注册表：换存储实现（内存 → Redis / 表）时，
 * 工作体一行不改。这也是「将来多实例」唯一需要改的地方。
 */
public interface AiTaskProgress {

    /** 声明本任务要处理多少项。单步任务（如 T-06）传 1。 */
    void total(int total);

    /**
     * 处理完一项。
     *
     * @param ok {@code true} 记成功，{@code false} 记失败
     */
    void advance(boolean ok);

    /**
     * 记一条失败原因（保留最后一条）。
     *
     * <p>批量任务里逐条失败都要留痕，但 {@code reason} 只放一条：给用户看的是
     * 「哪一批、什么类型」，逐条明细属于日志。留空串表示不覆盖已有原因。
     */
    void failReason(String reason);
}
