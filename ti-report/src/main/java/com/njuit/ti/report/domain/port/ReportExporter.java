package com.njuit.ti.report.domain.port;

import com.njuit.ti.report.domain.ReportMetric;
import com.njuit.ti.report.domain.ReportSnapshot;

import java.util.Map;

/**
 * 报告三格式导出端口（tasks 3.8.3/3.8.4；SCN-08、REQ-31、AC-38；P-52 从任务反推）。
 *
 * <p>三格式（docx/pdf/xlsx）由同一个 {@link ReportSnapshot} 渲染，端口只暴露「把快照导成某种格式」
 * 这一件事。AC-38「三格式内容一致」的保证来自**同源快照**：三份导出拿到的是同一个快照对象，
 * 各自抽出的指标数值自然一致。服务层不重新组织数值，Phase 5 的真实导出器（Docx/Pdf/Xlsx）
 * 实现本端口；本阶段测试用替身验证编排，不碰模板与文件 IO。
 *
 * <p>返回的是「格式字节/路径 + 快照」的轻量结果，Phase 5 可据 format 决定落盘还是流式返回。
 */
public interface ReportExporter {

    ExportResult export(ReportSnapshot snapshot, Format format);

    enum Format {
        DOCX, PDF, XLSX
    }

    record ExportResult(Format format, Map<String, ReportMetric> metrics, String location) {
        public ExportResult {
            if (format == null || location == null || location.isBlank()) {
                throw new IllegalArgumentException("导出格式与位置不能为空");
            }
        }
    }
}
