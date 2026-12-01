package com.njuit.ti.report.application;

import com.njuit.ti.common.enums.ReportState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.report.domain.AnnualReport;
import com.njuit.ti.report.domain.port.ReportExporter;
import com.njuit.ti.report.domain.repository.AnnualReportRepository;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * 年度报告查询与三格式导出（tasks 3.8.4；SCN-08、REQ-31/32、AC-38/39、BI-11）。
 *
 * <p><b>只读快照、不回算</b>：查询直接返回仓储里的 {@link AnnualReport}，导出把该报告已冻结的
 * 快照交给 {@link ReportExporter}。服务层不重新聚合指标——BI-11 口径唯一，报告数值来自生成
 * 当时那一份快照，数据事后修正也改不到它（AC-37）。三格式同源，数值一致是结构保证。
 *
 * <p>没有 edit / update 方法：归档记录不可编辑（AC-39），停改由聚合的归档冻结承载。
 */
public final class ReportQueryService {

    private final AnnualReportRepository repository;
    private final ReportExporter exporter;

    public ReportQueryService(AnnualReportRepository repository, ReportExporter exporter) {
        this.repository = Objects.requireNonNull(repository, "年度报告仓储不能为空");
        this.exporter = Objects.requireNonNull(exporter, "报告导出端口不能为空");
    }

    /** 按年度取报告；不存在显式 40401，不返回空对象。 */
    public AnnualReport findByYear(int reportYear) {
        return repository.findByYear(reportYear)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "年度报告不存在：%s", reportYear));
    }

    /** 三格式一次导出，全部来自同一份冻结快照（AC-38）。 */
    public Map<ReportExporter.Format, ReportExporter.ExportResult> exportAll(int reportYear) {
        AnnualReport report = findByYear(reportYear);
        if (!isExportable(report.status())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "报告尚未生成完成，不可导出：%s（状态 %s）", reportYear, report.status().code());
        }
        Map<ReportExporter.Format, ReportExporter.ExportResult> results = new EnumMap<>(ReportExporter.Format.class);
        for (ReportExporter.Format format : ReportExporter.Format.values()) {
            results.put(format, exporter.export(report.snapshot(), format));
        }
        return results;
    }

    /**
     * 已生成与数据不完整都可导出——后者带缺项标注导出是 spec SCN-08 要求的「不静默输出」。
     * 生成中与失败态没有可用快照，导出即 40901。
     */
    private static boolean isExportable(ReportState status) {
        return status == ReportState.GENERATED || status == ReportState.INCOMPLETE;
    }
}
