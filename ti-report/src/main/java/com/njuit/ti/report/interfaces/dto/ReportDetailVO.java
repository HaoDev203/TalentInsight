package com.njuit.ti.report.interfaces.dto;

/**
 * 报告详情（`GET /report/{reportYear}` 的响应体；plan 6.2 的 `{meta, snapshot}`）。
 *
 * <p>两段分开而不是拍平：`meta` 是当下状态（会随重新生成变化），`snapshot` 是生成当时的冻结口径
 * （永不回写，AC-39）。拍平后前端分不清哪个字段属于「现在」、哪个属于「当时」。
 */
public record ReportDetailVO(ReportVO meta, ReportSnapshotVO snapshot) {
}
