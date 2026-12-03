package com.njuit.ti.report.infra.export;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.report.domain.ReportSnapshot;
import com.njuit.ti.report.domain.port.ReportExporter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/**
 * 报告三格式导出的端口实现（tasks 5.3.4~5.3.7；SCN-08、REQ-31、AC-38）。
 *
 * <p>替代 Phase 5.1 的 {@code PendingReportExporter} 占位（P-74 闭环）：
 * 按 {@link Format} 分发到 {@link DocxReportExporter} / {@link PdfReportExporter} /
 * {@link XlsxReportExporter}，把渲染结果落到配置目录，返回带真实可读路径的
 * {@link ExportResult}——4.6.2 的下载端点用 {@code Files.isReadable(location)} 读文件，
 * 所以「只回字节不落盘」会让下载接口永远 40401。
 *
 * <p><b>{@code @Profile("!test")}</b>：Controller 测试用 {@code StubReportExporter}
 * 替身，本类与它不能同时进容器（同类型两个候选会让按接口注入失败）。
 *
 * <p><b>文件名带随机后缀</b>：同一份报告同年重新生成（D-17 一年一份、版本 +1）后
 * 再导出，不能覆盖上一次的文件——归档记录可能仍指向旧 location。
 */
@Profile("!test")
@Repository
public class FileReportExporter implements ReportExporter {

    private final Path exportDir;
    private final Map<Format, ReportRenderer> renderers;

    @Autowired
    public FileReportExporter(@Value("${ti.report.export-dir:./data/reports}") String dir) {
        this(Path.of(dir));
    }

    /** 供测试直接注入临时目录，不依赖 Spring。 */
    FileReportExporter(Path exportDir) {
        this.exportDir = exportDir;
        DocxReportExporter docx = new DocxReportExporter();
        Map<Format, ReportRenderer> map = new EnumMap<>(Format.class);
        map.put(Format.DOCX, docx);
        map.put(Format.PDF, new PdfReportExporter(docx));
        map.put(Format.XLSX, new XlsxReportExporter());
        this.renderers = Map.copyOf(map);
    }

    @Override
    public ExportResult export(ReportSnapshot snapshot, Format format) {
        if (format == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "导出格式必填（docx/pdf/xlsx）");
        }
        ReportRenderer renderer = renderers.get(format);
        try {
            Files.createDirectories(exportDir);
            Path file = exportDir.resolve("report-" + UUID.randomUUID() + "." + renderer.extension());
            Files.write(file, renderer.render(snapshot));
            return new ExportResult(format, snapshot.metrics(), file.toString());
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR,
                    "报告导出落盘失败（%s）：%s", format.name(), e.getMessage());
        }
    }
}
