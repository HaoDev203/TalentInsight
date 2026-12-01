package com.njuit.ti.report.interfaces.dto;

/**
 * 生成年度报告的受理结果（`POST /report/generate` 的响应体；plan 6.2；tasks 4.6.2）。
 *
 * @param reportId 受理号（`RPT-<年度>-<uuid>`）。plan 6.2 原写 `{reportId, status}`，而「一年一份」
 *                 （D-17/UK-31）下报告的稳定标识就是年度、没有独立的对外 id，故此处置为受理号，
 *                 查询与下载的路径参数用 {@code reportYear}（人类裁决 2026-12-01）
 * @param status   四态之一；本期同步完成快照固化，故正常情况下直接是 `已生成` / `数据不完整`
 */
public record ReportGenerateVO(String reportId, int reportYear, int reportVersion, String status) {
}
