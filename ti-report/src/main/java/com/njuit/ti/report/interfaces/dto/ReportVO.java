package com.njuit.ti.report.interfaces.dto;

import com.njuit.ti.report.domain.AnnualReport;

/**
 * 年度报告元数据视图（`GET /report/{reportYear}`；plan 6.2；tasks 3.10.5、4.6.2）。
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

    /** 下载路由前缀；路径参数是**年度**而非行 id（一年一份，D-17/UK-31）。 */
    private static final String DOWNLOAD_PATH = "/api/v1/report/%d/download?format=";

    /**
     * 领域对象 → 视图。
     *
     * <p>下载入口只在可导出时给出（{@code ReportState.canExport()}）：`生成中` 与 `失败` 没有可用快照，
     * 给一个点了就 40901 的链接，用户会以为是故障。**不给空串、给 {@code null}**——空串会被前端渲染成
     * 一个可点的假链接。
     */
    public static ReportVO of(AnnualReport report) {
        boolean exportable = report.status().canExport();
        int year = report.reportYear();
        return new ReportVO(report.id(), year, report.reportVersion(), report.status().code(),
                report.title(),
                exportable ? DOWNLOAD_PATH.formatted(year) + "docx" : null,
                exportable ? DOWNLOAD_PATH.formatted(year) + "pdf" : null,
                exportable ? DOWNLOAD_PATH.formatted(year) + "xlsx" : null,
                report.archivedAt() == null ? null : report.archivedAt().toString());
    }
}
