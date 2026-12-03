package com.njuit.ti.common.task;

import java.time.Instant;

/**
 * 任务状态快照（tasks 5.5.5；plan 6.2 的 `ai-tasks` 响应体）。
 *
 * <p><b>不可变</b>：每次进度变化换一个新快照，读侧永远看到自洽的一组字段。
 * 若用可变对象逐字段 set，前端可能读到「success 已经加了、progress 还没算」的中间态——
 * 进度条会跳一下再退回去，用户以为任务在重跑。
 *
 * <p>{@code total} 未知时为 0，此时 {@code progress} 也是 0：
 * 「不知道总量」与「完成 0%」在界面上要分开表达，不能都画成空进度条。
 */
public record AiTaskSnapshot(
        String taskId,
        String kind,
        AiTaskStatus status,
        int total,
        int success,
        int failed,
        double progress,
        String reason,
        Instant createdAt,
        Instant updatedAt) {

    public static AiTaskSnapshot queued(String taskId, String kind, Instant now) {
        return new AiTaskSnapshot(taskId, kind, AiTaskStatus.QUEUED,
                0, 0, 0, 0.0, null, now, now);
    }

    public AiTaskSnapshot withStatus(AiTaskStatus next, Instant now) {
        return new AiTaskSnapshot(taskId, kind, next, total, success, failed,
                progress, reason, createdAt, now);
    }

    public AiTaskSnapshot withTotal(int newTotal, Instant now) {
        return new AiTaskSnapshot(taskId, kind, status, newTotal, success, failed,
                ratio(success + failed, newTotal), reason, createdAt, now);
    }

    /** 记一次成功或失败；{@code failureReason} 为空表示这一次成功。 */
    public AiTaskSnapshot advance(boolean ok, String failureReason, Instant now) {
        int nextSuccess = ok ? success + 1 : success;
        int nextFailed = ok ? failed : failed + 1;
        String nextReason = failureReason == null || failureReason.isBlank()
                ? reason : failureReason;
        return new AiTaskSnapshot(taskId, kind, status, total, nextSuccess, nextFailed,
                ratio(nextSuccess + nextFailed, total), nextReason, createdAt, now);
    }

    public AiTaskSnapshot failed(String failureReason, Instant now) {
        return new AiTaskSnapshot(taskId, kind, AiTaskStatus.FAILED, total, success, failed,
                progress, failureReason, createdAt, now);
    }

    /** 只换原因，不改计数——批量任务里 `advance(false)` 已经记过失败，别再计一次。 */
    public AiTaskSnapshot withReason(String newReason, Instant now) {
        return new AiTaskSnapshot(taskId, kind, status, total, success, failed,
                progress, newReason, createdAt, now);
    }

    private static double ratio(int done, int total) {
        if (total <= 0) {
            return 0.0;
        }
        return Math.min(1.0, Math.max(0.0, (double) done / total));
    }
}
