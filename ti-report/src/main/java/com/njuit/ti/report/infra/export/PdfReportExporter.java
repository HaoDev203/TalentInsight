package com.njuit.ti.report.infra.export;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.report.domain.ReportSnapshot;
import com.njuit.ti.report.domain.port.ReportExporter.Format;
import fr.opensagres.poi.xwpf.converter.pdf.PdfConverter;
import fr.opensagres.poi.xwpf.converter.pdf.PdfOptions;
import org.apache.poi.xwpf.usermodel.XWPFDocument;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * pdf 报告渲染（tasks 5.3.6；SCN-08、REQ-31、AC-38）。
 *
 * <p><b>由 docx 派生，不另写排版</b>：本类先调 {@link DocxReportExporter#render}
 * 拿到同一份快照渲染出的 docx，再用 xdocreport 的 {@link PdfConverter} 把
 * {@link XWPFDocument} 转成 PDF。转换调用是本类唯一的排版来源——没有第二套
 * iText 画表格/画段落的代码，故三格式的段落与数值天然一致（AC-38）。
 *
 * <p>转换失败（模板坏、字体缺失）显式抛 {@link BusinessException}，不返回半个 PDF；
 * 报告导出是交付物，坏文件比明确失败代价大得多（同 P-74 的裁决）。
 */
final class PdfReportExporter implements ReportRenderer {

    private final DocxReportExporter docx;

    PdfReportExporter(DocxReportExporter docx) {
        this.docx = docx;
    }

    @Override
    public Format format() {
        return Format.PDF;
    }

    @Override
    public String extension() {
        return "pdf";
    }

    @Override
    public byte[] render(ReportSnapshot snapshot) throws IOException {
        byte[] docxBytes = docx.render(snapshot);
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try {
                PdfConverter.getInstance().convert(document, out, PdfOptions.create());
            } catch (Exception e) {
                throw new BusinessException(ErrorCode.SYSTEM_ERROR,
                        "报告 PDF 转换失败：%s", e.getMessage());
            }
            if (out.size() == 0) {
                throw new BusinessException(ErrorCode.SYSTEM_ERROR,
                        "报告 PDF 转换产物为空");
            }
            return out.toByteArray();
        }
    }
}
