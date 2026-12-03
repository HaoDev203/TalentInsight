package com.njuit.ti.report.application;

import com.lowagie.text.pdf.PdfReader;
import com.njuit.ti.common.enums.ReportState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.report.domain.AnnualReport;
import com.njuit.ti.report.domain.ReportMetric;
import com.njuit.ti.report.domain.port.AnalysisDataReader;
import com.njuit.ti.report.domain.port.FakeAnalysisDataReader;
import com.njuit.ti.report.domain.port.ReportExporter;
import com.njuit.ti.report.domain.repository.InMemoryAnnualReportRepository;
import com.njuit.ti.report.infra.export.FileReportExporter;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 5.8.5 报告全流程（tasks 5.8.5；SCN-08、REQ-30~32、AC-37/AC-38/AC-39、BI-11）。
 *
 * <p>四步在 {@link #runWholeFlow()} 里<b>真实串跑</b>：生成 → 三格式导出 → 归档 → 次年查阅。
 * 任一步抛异常，下面四个用例都会红，因此「四步串跑通过」本身就是判据；随后每个用例只负责
 * 验证一个小点，失败时能直接定位到是哪一步的哪个观测量。
 *
 * <p><b>夹具</b>：复用 {@code ReportTestFixtures} 装配的两个替身——
 * {@link InMemoryAnnualReportRepository} 与 {@link FakeAnalysisDataReader}（纯 Java {@code new}，
 * 不起 Spring 上下文）。但<b>不</b>用其中的 {@code StubReportExporter}：它只回一个假路径，
 * 无法满足「三格式真实文件导出」，故 {@link ReportQueryService} 注入 5.3 的真实
 * {@link FileReportExporter}，把 docx/pdf/xlsx 落到 {@code @TempDir} 并逐一解析验证。
 *
 * <p>次年查阅前故意把取数侧的口径版本改成 {@code CALC-2.0}、MET-01 改成 999：
 * 查询只读冻结快照（AC-37），故 {@code calculatorVersion} 与指标值仍须等于生成当时。
 * 这让「口径可追溯」是可证伪的断言，而不是读同一个对象必然相等的空话。
 *
 * <p>对应 tasks 5.8.5。
 */
@DisplayName("5.8.5 报告全流程（生成 → 三格式真实导出 → 归档 → 次年查阅）")
class ReportFlowIT {

    private static final int YEAR = 2026;
    private static final String VERSION_AT_GENERATE = "CALC-1.0";
    private static final LocalDateTime ARCHIVED_AT = LocalDateTime.of(2027, 1, 15, 10, 0);

    @TempDir
    Path tempDir;

    private InMemoryAnnualReportRepository repository;
    private FakeAnalysisDataReader reader;
    private ReportGenerateService generateService;
    private ReportQueryService queryService;

    private ReportGenerateService.GenerateResult generateResult;
    private Map<ReportExporter.Format, ReportExporter.ExportResult> exports;
    private Map<String, ReportMetric> metricsAtGenerate;
    private String versionAtGenerate;
    private AnnualReport nextYearView;

    @BeforeEach
    void runWholeFlow() {
        repository = new InMemoryAnnualReportRepository();
        reader = new FakeAnalysisDataReader();
        generateService = new ReportGenerateService(repository, reader);
        queryService = new ReportQueryService(repository, new FileReportExporter(tempDir.toString()));

        Map<String, ReportMetric> metrics = new LinkedHashMap<>();
        metrics.put("MET-01", ReportMetric.of(347.0));
        metrics.put("MET-07", ReportMetric.of(98.3));
        reader.put(YEAR, new AnalysisDataReader.ReportData("2026-01", "2026-12",
                VERSION_AT_GENERATE, Map.of("met07.weight.freq", "0.5"), metrics));

        // ① 生成
        generateResult = generateService.generate(YEAR, 9L);
        AnnualReport generated = repository.findByYear(YEAR).orElseThrow();
        versionAtGenerate = generated.snapshot().calculatorVersion();
        metricsAtGenerate = generated.snapshot().metrics();

        // ② 三格式真实文件导出（归档前，状态可导出）
        exports = queryService.exportAll(YEAR);

        // ③ 归档（次年 1 月，冻结全部修改入口）
        AnnualReport toArchive = repository.findByYear(YEAR).orElseThrow();
        toArchive.archive(ARCHIVED_AT);
        repository.save(toArchive);

        // 模拟次年数据源升级：口径版本变了、指标被修正；查询不得回算
        Map<String, ReportMetric> drifted = new LinkedHashMap<>(metrics);
        drifted.put("MET-01", ReportMetric.of(999.0));
        reader.put(YEAR, new AnalysisDataReader.ReportData("2026-01", "2026-12",
                "CALC-2.0", Map.of(), drifted));

        // ④ 次年查阅
        nextYearView = queryService.findByYear(YEAR);
    }

    @Test
    @DisplayName("① 生成：一年一份、状态已生成、口径与指标随快照固化")
    void generatesOneFrozenReport() {
        assertThat(generateResult.taskId()).isNotBlank();
        assertThat(generateResult.reportYear()).isEqualTo(YEAR);
        assertThat(generateResult.status()).isEqualTo(ReportState.GENERATED);
        assertThat(repository.size()).isEqualTo(1);
        assertThat(versionAtGenerate).isEqualTo(VERSION_AT_GENERATE);
        assertThat(metricsAtGenerate)
                .containsEntry("MET-01", ReportMetric.of(347.0))
                .containsEntry("MET-07", ReportMetric.of(98.3));
    }

    @Test
    @DisplayName("② 三格式导出为真实可读文件（非空 / 魔数正确 / 同源指标一致）")
    void exportsThreeRealFiles() throws Exception {
        assertThat(exports).containsOnlyKeys(ReportExporter.Format.values());

        for (Map.Entry<ReportExporter.Format, ReportExporter.ExportResult> entry : exports.entrySet()) {
            ReportExporter.Format format = entry.getKey();
            ReportExporter.ExportResult result = entry.getValue();
            Path file = Path.of(result.location());

            assertThat(result.format()).isEqualTo(format);
            assertThat(Files.isRegularFile(file)).as("%s 应落盘为真实文件", format).isTrue();
            assertThat(Files.isReadable(file)).as("%s 文件可读", format).isTrue();
            byte[] bytes = Files.readAllBytes(file);
            assertThat(bytes.length).as("%s 文件不得为空", format).isPositive();
            assertThat(result.metrics())
                    .as("%s 与生成时快照同源，数值一致（AC-38）", format)
                    .isEqualTo(metricsAtGenerate);

            if (format == ReportExporter.Format.PDF) {
                assertThat(new String(bytes, 0, Math.min(4, bytes.length), StandardCharsets.US_ASCII))
                        .as("真实 PDF 以 %PDF 开头").isEqualTo("%PDF");
            } else {
                assertThat(bytes[0]).as("%s 是 OOXML(ZIP) 包", format).isEqualTo((byte) 'P');
                assertThat(bytes[1]).isEqualTo((byte) 'K');
            }
        }
    }

    @Test
    @DisplayName("③ 三格式内容可解析：docx 带口径版本、pdf 可打开、xlsx 数值为 NUMERIC 且与快照同值")
    void exportedFilesAreGenuinelyParsable() throws Exception {
        byte[] docx = bytesOf(ReportExporter.Format.DOCX);
        byte[] pdf = bytesOf(ReportExporter.Format.PDF);
        byte[] xlsx = bytesOf(ReportExporter.Format.XLSX);

        assertThat(docxText(docx)).contains(VERSION_AT_GENERATE);
        PdfReader pdfReader = new PdfReader(pdf);
        try {
            assertThat(pdfReader.getNumberOfPages()).isPositive();
        } finally {
            pdfReader.close();
        }
        assertThat(xlsxValue(xlsx, "MET-01"))
                .as("xlsx 的 MET-01 必须是数字类型且等于快照的 347.0")
                .isEqualTo(347.0);
        assertThat(xlsxValue(xlsx, "MET-07")).isEqualTo(98.3);
    }

    @Test
    @DisplayName("④ 归档冻结：次年查阅的 calculatorVersion 与生成时相同，不随数据源升级")
    void archivedReportKeepsFrozenVersionNextYear() {
        assertThat(nextYearView.isArchived()).isTrue();
        assertThat(nextYearView.archivedAt()).isEqualTo(ARCHIVED_AT);
        assertThat(nextYearView.snapshot().calculatorVersion())
                .as("AC-39：次年查阅仍按生成当时的口径版本")
                .isEqualTo(versionAtGenerate);
        assertThat(versionAtGenerate).isEqualTo(VERSION_AT_GENERATE);
        assertThat(nextYearView.snapshot().metrics()).isEqualTo(metricsAtGenerate);
        assertThat(nextYearView.snapshot().dataStartMonth()).isEqualTo("2026-01");
        assertThat(nextYearView.snapshot().dataEndMonth()).isEqualTo("2026-12");

        // 归档记录只读：重新生成走 rejectIfArchived，报 40901
        assertThatThrownBy(() -> generateService.generate(YEAR, 10L))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.STATE_CONFLICT));
    }

    // ------------------------------------------------------------------ 辅助

    private byte[] bytesOf(ReportExporter.Format format) throws Exception {
        return Files.readAllBytes(Path.of(exports.get(format).location()));
    }

    private static String docxText(byte[] docx) throws Exception {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
            StringBuilder text = new StringBuilder();
            for (XWPFParagraph paragraph : doc.getParagraphs()) {
                text.append(paragraph.getText()).append('\n');
            }
            return text.toString();
        }
    }

    private static double xlsxValue(byte[] xlsx, String metricCode) throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            Sheet sheet = workbook.getSheetAt(0);
            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                if (metricCode.equals(row.getCell(0).getStringCellValue())) {
                    assertThat(row.getCell(1).getCellType())
                            .as("%s 的指标值单元格必须是数字类型", metricCode)
                            .isEqualTo(CellType.NUMERIC);
                    return row.getCell(1).getNumericCellValue();
                }
            }
            throw new AssertionError("xlsx 缺少指标行：" + metricCode);
        }
    }
}
