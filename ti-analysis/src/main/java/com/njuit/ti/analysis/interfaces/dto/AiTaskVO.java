package com.njuit.ti.analysis.interfaces.dto;

import com.njuit.ti.common.task.AiTaskSnapshot;

/**
 * AI 任务状态响应（`GET /api/v1/analysis/ai-tasks/{taskId}`；plan 6.2、5.3.1）。
 *
 * <p><b>{@code status} 用枚举名而不是中文</b>：前端要按「是否终态」分支，
 * 中文标签一旦被改一个字（「成功」→「已完成」），所有终态判断会静默失效，
 * 表现成「任务跑完了但页面一直转圈」。中文只用于展示，由前端映射。
 *
 * <p>{@code progress} 是 0~1 的比例，不是百分数：前端画进度条时再乘 100，
 * 避免「有人当百分数用」和「有人当比例用」两种读法同时存在。
 */
public record AiTaskVO(
        String taskId,
        String status,
        int total,
        int success,
        int failed,
        double progress,
        String reason) {

    public static AiTaskVO of(AiTaskSnapshot snapshot) {
        return new AiTaskVO(snapshot.taskId(), snapshot.status().name(), snapshot.total(),
                snapshot.success(), snapshot.failed(), snapshot.progress(), snapshot.reason());
    }
}
