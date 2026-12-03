package com.njuit.ti.common.task;

/**
 * 任务排队已满（tasks 5.5.5；plan 5.3.1）。
 *
 * <p>线程池用 {@code AbortPolicy}：拒绝时由调用方立即转 `409/40901`，
 * 而不是把 HTTP 线程拉去跑模型（`CallerRunsPolicy`）——那等于在超时硬顶下退回同步，
 * 且会让请求线程无声地卡几十秒，连「排队已满」都提示不出来。
 */
public class TaskQueueFullException extends RuntimeException {

    public TaskQueueFullException(String message) {
        super(message);
    }
}
