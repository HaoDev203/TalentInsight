package com.njuit.ti.report.infra.export;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.njuit.ti.report.domain.ReportMetric;
import com.njuit.ti.report.domain.ReportSnapshot;
import com.njuit.ti.report.domain.port.ReportExporter;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 三格式导出（tasks 5.3.4；SCN-08、REQ-31、AC-38、BI-11/12）。
 *
 * <p>按用户裁决「课程项目、精简但不放弃」——5 例：
 * ① 同一快照三格式各抽 3 指标（1000 / 347 / 98.3）逐一比对；
 * ② docx 模板外置且占位替换生效；③ pdf 文本与 docx 同源；
 * ④ xlsx 数值单元格是 NUMERIC、行数与快照一致；
 * ⑤ 不可计算指标不写 0（BI-12）。
 * 不做 1 万行压测、不做像素级 PDF 排版对比，那与课程项目的验收目标无关。
 */
class ReportExporterTest {

    @TempDir
    Path tempDir;

    private final FileReportExporter exporter = new FileReportExporter(Path.of("build/test-report-export"));

    private static ReportSnapshot snapshot() {
        Map<String, ReportMetric> metrics = new LinkedHashMap<>();
        metrics.put("MET-01", ReportMetric.of(1000));
        metrics.put("MET-03", ReportMetric.of(347));
        metrics.put("MET-06", ReportMetric.of(98.3));
        return new ReportSnapshot("2026-01", "2026-12", "CALC-1.0", Map.of(), metrics);
    }

    /** 同一快照导三格式，抽 3 个指标断言数值一致（AC-38 的核心判据）。 */
    @Test
    void threeFormatsCarrySameThreeMetricValues() throws Exception {
        ReportSnapshot snapshot = snapshot();
        FileReportExporter local = new FileReportExporter(tempDir);

        Map<ReportExporter.Format, byte[]> bytes = new LinkedHashMap<>();
        for (ReportExporter.Format format : ReportExporter.Format.values()) {
            ReportExporter.ExportResult r = local.export(snapshot, format);
            assertThat(Files.isReadable(Path.of(r.location()))).isTrue();
            bytes.put(format, Files.readAllBytes(Path.of(r.location())));
        }

        String docxText = docxText(bytes.get(ReportExporter.Format.DOCX));
        String pdfText = pdfText(bytes.get(ReportExporter.Format.PDF));
        Map<String, Double> xlsxValues = xlsxValues(bytes.get(ReportExporter.Format.XLSX));

        for (String expected : new String[]{"1000", "347", "98.3"}) {
            assertThat(docxText).as("docx 含 %s", expected).contains(expected);
            assertThat(pdfText).as("pdf 含 %s", expected).contains(expected);
        }
        assertThat(xlsxValues)
                .containsEntry("MET-01", 1000.0)
                .containsEntry("MET-03", 347.0)
                .containsEntry("MET-06", 98.3);
    }

    /** docx 模板外置：标题、口径版本、说明段落都来自模板，占位符被替换掉。 */
    @Test
    void docxUsesExternalTemplateWithoutHardcodedParagraphs() throws Exception {
        FileReportExporter local = new FileReportExporter(tempDir);
        byte[] docx = Files.readAllBytes(Path.of(
                local.export(snapshot(), ReportExporter.Format.DOCX).location()));
        String text = docxText(docx);

        assertThat(text).contains("2026 年度专业人才需求分析报告");
        assertThat(text).contains("2026-01 至 2026-12");
        assertThat(text).contains("CALC-1.0");
        assertThat(text).contains("说明：不可计算的指标");  // 模板里的说明段落，代码不写死
        assertThat(text).doesNotContain("{{");
    }

    /** pdf 由 docx 派生：转换后文本含与 docx 相同的指标行（不是另写一套排版）。 */
    @Test
    void pdfIsDerivedFromDocx() throws Exception {
        FileReportExporter local = new FileReportExporter(tempDir);
        byte[] docx = Files.readAllBytes(Path.of(
                local.export(snapshot(), ReportExporter.Format.DOCX).location()));
        byte[] pdf = Files.readAllBytes(Path.of(
                local.export(snapshot(), ReportExporter.Format.PDF).location()));

        assertThat(pdf).startsWith("%PDF".getBytes());
        assertThat(pdfText(pdf)).contains(DocxReportExporter.formatMetricLines(snapshot()));
    }

    /** xlsx 明细行数与快照一致，数值单元格是数字类型（非文本）。 */
    @Test
    void xlsxHasNumericCellsAndMatchingRowCount() throws Exception {
        FileReportExporter local = new FileReportExporter(tempDir);
        byte[] xlsx = Files.readAllBytes(Path.of(
                local.export(snapshot(), ReportExporter.Format.XLSX).location()));

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            org.apache.poi.ss.usermodel.Sheet sheet = wb.getSheetAt(0);
            assertThat(sheet.getLastRowNum()).isEqualTo(snapshot().metrics().size()); // 含表头 → 3 行数据 = lastRowNum 3
            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                Cell value = row.getCell(1);
                assertThat(value.getCellType()).isEqualTo(CellType.NUMERIC);
                assertThat(value.getNumericCellValue()).isPositive();
            }
        }
    }

    /** 不可计算指标：三格式都写原因，不写 0（BI-12）。 */
    @Test
    void uncomputableMetricIsNeverWrittenAsZero() throws Exception {
        Map<String, ReportMetric> metrics = new LinkedHashMap<>();
        metrics.put("MET-01", ReportMetric.of(1000));
        metrics.put("MET-09", ReportMetric.uncomputable("口径未接入"));
        ReportSnapshot withGap = new ReportSnapshot("2026-01", "2026-12", "CALC-1.0", Map.of(), metrics);
        FileReportExporter local = new FileReportExporter(tempDir);

        Map<ReportExporter.Format, byte[]> bytes = new LinkedHashMap<>();
        for (ReportExporter.Format format : ReportExporter.Format.values()) {
            bytes.put(format, Files.readAllBytes(Path.of(local.export(withGap, format).location())));
        }
        assertThat(docxText(bytes.get(ReportExporter.Format.DOCX)))
                .contains("不可计算（口径未接入）");
        assertThat(pdfText(bytes.get(ReportExporter.Format.PDF)))
                .contains("不可计算（口径未接入）");
        try (XSSFWorkbook wb = new XSSFWorkbook(
                new ByteArrayInputStream(bytes.get(ReportExporter.Format.XLSX)))) {
            Row row = wb.getSheetAt(0).getRow(2);
            assertThat(row.getCell(1).getCellType()).isEqualTo(CellType.BLANK);
            assertThat(row.getCell(2).getStringCellValue()).isEqualTo("口径未接入");
        }
    }

    private static String docxText(byte[] docx) throws Exception {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
            StringBuilder sb = new StringBuilder();
            for (XWPFParagraph p : doc.getParagraphs()) {
                sb.append(p.getText()).append('\n');
            }
            return sb.toString();
        }
    }

    private static String pdfText(byte[] pdf) throws Exception {
        PdfReader reader = new PdfReader(pdf);
        try {
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i <= reader.getNumberOfPages(); i++) {
                sb.append(extractor.getTextFromPage(i));
            }
            return sb.toString();
        } finally {
            reader.close();
        }
    }

    private static Map<String, Double> xlsxValues(byte[] xlsx) throws Exception {
        Map<String, Double> values = new LinkedHashMap<>();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            org.apache.poi.ss.usermodel.Sheet sheet = wb.getSheetAt(0);
            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                values.put(row.getCell(0).getStringCellValue(), row.getCell(1).getNumericCellValue());
            }
        }
        return values;
    }
}
