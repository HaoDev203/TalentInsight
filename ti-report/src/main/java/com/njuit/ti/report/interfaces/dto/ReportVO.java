package com.njuit.ti.report.interfaces.dto;

/**
 * 年度报告元数据视图（`GET /report/{id}`；plan 6.2；tasks 3.10.5）。
 *
 * @param status      四态之一（GENERATING/GENERATED/INCOMPLETE/FAILED），归档是时间戳非第五态
 * @param downloadUrl 各格式下载入口（短时令牌由 5.4.3 签发，此处只给路由）
 */
public record ReportVO(
        Long reportId,
        int reportYear,
        int reportVersion,
        String status,
        String title,
        String docxUrl,
        String pdfUrl,
        String xlsxUrl,
        String archivedAt) {
}
