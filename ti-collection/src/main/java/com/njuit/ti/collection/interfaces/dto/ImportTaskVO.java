package com.njuit.ti.collection.interfaces.dto;

/**
 * 导入任务状态视图（`GET /import-tasks/{id}`；plan 6.2；tasks 3.10.1）。
 *
 * @param progress 进度百分比；不可计算时为 null（BI-12，不用 0 冒充）
 * @param reason   不可计算/失败原因，plan 6.1 要求出参带 reason
 */
public record ImportTaskVO(
        Long taskId,
        String status,
        int total,
        int success,
        int failed,
        Double progress,
        String reason) {
}
