package com.njuit.ti.report.interfaces;

import com.njuit.ti.report.domain.AnnualReport;
import com.njuit.ti.report.domain.ReportMetric;
import com.njuit.ti.report.domain.ReportSnapshot;
import com.njuit.ti.report.domain.port.AnalysisDataReader;
import com.njuit.ti.report.domain.port.FakeAnalysisDataReader;
import com.njuit.ti.report.domain.port.ReportExporter;
import com.njuit.ti.report.domain.repository.InMemoryAnnualReportRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * tasks 4.6.1 / 4.6.2：年度报告生成、查询与三格式下载（SCN-08、REQ-30/31/32、AC-37/38/39）。
 *
 * <p>三条判据的落点：
 * <ol>
 *   <li><b>三格式 MIME 分别为 docx/pdf/xlsx 对应值</b>——逐格式断言 `Content-Type` 真值，
 *       不是「都是 200」。全用 `application/octet-stream` 也能全绿，但浏览器会把 docx 存成
 *       「未知文件」，用户双击打不开；</li>
 *   <li><b>未生成完成时 40901</b>——`生成中` 与 `失败` 都没有可用快照，导出只会给出半成品；
 *       状态码与 code 都要对（plan 6.1），只看其中一项会让「409 + 50000」这种组合漏过去；</li>
 *   <li><b>下载走流式、不整体读入内存</b>——响应用 `FileSystemResource`，由消息转换器逐块拷到
 *       输出流；用例断言 **字节内容与文件一致**（证明真的从文件读，而不是把快照重新渲染一遍，
 *       那会让「导出」与「快照」成为两套内容来源）。</li>
 * </ol>
 *
 * <p>另加两条超出字面判据但必须有的：`format` 缺失/未知一律 `40001`（猜一个默认格式会让用户
 * 点了 PDF 却拿到 docx）；矩阵四角色校验（该行是负责人 ○、数据分析员 ●，其余 —）。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(ReportTestFixtures.class)
@DisplayName("4.6.1/4.6.2 年度报告（REQ-30/31 · AC-37/38/39）")
class ReportControllerTest {

    private static final String ANALYST_ID = "7";
    private static final String ANALYST_ROLES = "DATA_ANALYST";
    private static final String ANALYST_SCOPE = "GRANTED";
    private static final String LEADER_ID = "5";
    private static final String LEADER_ROLES = "MAJOR_LEADER";
    private static final String LEADER_SCOPE = "ALL";

    private static final MediaType DOCX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    private static final MediaType XLSX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemoryAnnualReportRepository repository;

    @Autowired
    private FakeAnalysisDataReader reader;

    @Autowired
    private StubReportExporter exporter;

    @BeforeEach
    void reset() {
        repository.clear();
        reader.clear();
        exporter.clear();
    }

    // --- 生成 ---

    @Test
    @DisplayName("生成：返回受理号与状态，不返回文件内容（异步受理语义）")
    void generatesAndReturnsHandle() throws Exception {
        prepareReport(2026);

        mockMvc.perform(post("/api/v1/report/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reportYear":2026}
                                """)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reportId").value(notNullValue()))
                .andExpect(jsonPath("$.data.reportYear").value(2026))
                .andExpect(jsonPath("$.data.reportVersion").value(1))
                .andExpect(jsonPath("$.data.status").value("已生成"))
                // 受理响应里没有文件内容：报告本体走下载端点
                .andExpect(jsonPath("$.data.content").doesNotExist())
                .andExpect(jsonPath("$.data.snapshot").doesNotExist());
    }

    @Test
    @DisplayName("生成：存在不可计算指标 → 数据不完整（不静默输出）")
    void incompleteMetricsMarkReportIncomplete() throws Exception {
        Map<String, ReportMetric> metrics = new LinkedHashMap<>();
        metrics.put("MET-01", ReportMetric.of(347.0));
        metrics.put("MET-10", ReportMetric.uncomputable("导入数据不足 1000 条"));
        reader.put(2026, new AnalysisDataReader.ReportData("2026-01", "2026-12", "CALC-1.0",
                Map.of(), metrics));

        mockMvc.perform(post("/api/v1/report/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportYear\":2026}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("数据不完整"));
    }

    @Test
    @DisplayName("生成：缺请求体/年度非正/未知格式 均 40001")
    void rejectsBadGenerateRequests() throws Exception {
        prepareReport(2026);

        mockMvc.perform(post("/api/v1/report/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(post("/api/v1/report/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportYear\":0}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        // 未知格式必须拒：静默忽略会让调用方以为「只要 md」这件事生效了
        mockMvc.perform(post("/api/v1/report/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportYear\":2026,\"formats\":[\"md\"]}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("md")));
    }

    // --- 查询 ---

    @Test
    @DisplayName("查询：meta 给状态与下载入口，snapshot 给当时口径（AC-39）")
    void detailExposesFrozenSnapshot() throws Exception {
        prepareReport(2026);
        generate(2026);

        mockMvc.perform(get("/api/v1/report/2026")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.meta.reportYear").value(2026))
                .andExpect(jsonPath("$.data.meta.status").value("已生成"))
                .andExpect(jsonPath("$.data.meta.docxUrl").value(
                        containsString("/api/v1/report/2026/download?format=docx")))
                .andExpect(jsonPath("$.data.snapshot.calculatorVersion").value("CALC-1.0"))
                .andExpect(jsonPath("$.data.snapshot.dataStartMonth").value("2026-01"))
                .andExpect(jsonPath("$.data.snapshot.paramValues.heatWeight").value("0.5"))
                .andExpect(jsonPath("$.data.snapshot.metrics.MET-01.value").value(347.0));
    }

    @Test
    @DisplayName("查询：不可导出时不给下载入口（null 而非空串）；年度不存在 40401")
    void detailHidesDownloadWhenNotExportable() throws Exception {
        // 直接落一行「生成中」的报告：生成服务总会推进到终态，只能从仓储侧构造
        repository.save(new AnnualReport(null, 2025, "2025 年度专业人才需求分析报告",
                snapshotOf(Map.of("MET-01", ReportMetric.of(1.0))), 1L));

        mockMvc.perform(get("/api/v1/report/2025")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.meta.status").value("生成中"))
                .andExpect(jsonPath("$.data.meta.docxUrl").value(nullValue()));

        mockMvc.perform(get("/api/v1/report/2099")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40401));
    }

    // --- 下载 ---

    @Test
    @DisplayName("下载：三格式各自的 MIME 与文件名后缀，内容来自导出的文件（流式）")
    void downloadServesThreeFormats() throws Exception {
        prepareReport(2026);
        generate(2026);

        assertDownload("docx", DOCX, ".docx", ReportExporter.Format.DOCX);
        assertDownload("pdf", MediaType.APPLICATION_PDF, ".pdf", ReportExporter.Format.PDF);
        assertDownload("xlsx", XLSX, ".xlsx", ReportExporter.Format.XLSX);
    }

    @Test
    @DisplayName("下载：未生成完成 40901（状态码与 code 都要对）")
    void downloadNotGeneratedIsConflict() throws Exception {
        repository.save(new AnnualReport(null, 2025, "2025 年度专业人才需求分析报告",
                snapshotOf(Map.of("MET-01", ReportMetric.of(1.0))), 1L));

        mockMvc.perform(get("/api/v1/report/2025/download?format=pdf")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40901));
    }

    @Test
    @DisplayName("下载：缺/未知 format 40001；文件未落盘 40401")
    void downloadRejectsBadFormatAndMissingFile() throws Exception {
        prepareReport(2026);
        generate(2026);

        mockMvc.perform(get("/api/v1/report/2026/download")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(get("/api/v1/report/2026/download?format=md")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        // 导出器「成功」但文件不存在（Phase 5 落盘失败的真实形态）
        exporter.setMissing(true);
        mockMvc.perform(get("/api/v1/report/2026/download?format=pdf")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40401));
    }

    // --- 权限 ---

    @Test
    @DisplayName("权限：负责人与数据分析员可用；审计员与教师 40301（矩阵其余四角色皆 —）")
    void enforcesMatrixRoles() throws Exception {
        prepareReport(2026);
        generate(2026);

        // 负责人：年度报告生成行是 ○，接口层放行（审批流程在矩阵之外）
        mockMvc.perform(post("/api/v1/report/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportYear\":2026}")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk());

        for (String[] other : new String[][]{
                {"3", "AUDITOR", "GRANTED"},
                {"9", "TEACHER", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"}}) {
            mockMvc.perform(get("/api/v1/report/2026")
                            .header("X-User-Id", other[0])
                            .header("X-User-Roles", other[1])
                            .header("X-User-Data-Scope", other[2]))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(40301));

            mockMvc.perform(get("/api/v1/report/2026/download?format=pdf")
                            .header("X-User-Id", other[0])
                            .header("X-User-Roles", other[1])
                            .header("X-User-Data-Scope", other[2]))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(40301));
        }
    }

    // --- 夹具 ---

    private void assertDownload(String format, MediaType expectedType, String suffix,
                                ReportExporter.Format expectedFormat) throws Exception {
        mockMvc.perform(get("/api/v1/report/2026/download?format=" + format)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(expectedType))
                .andExpect(header().string("Content-Disposition", containsString(suffix)))
                .andExpect(content().string(StubReportExporter.payloadOf(expectedFormat)));
    }

    private void generate(int reportYear) throws Exception {
        mockMvc.perform(post("/api/v1/report/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportYear\":%d}".formatted(reportYear))
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk());
    }

    private void prepareReport(int reportYear) {
        Map<String, ReportMetric> metrics = new LinkedHashMap<>();
        metrics.put("MET-01", ReportMetric.of(347.0));
        metrics.put("MET-07", ReportMetric.of(98.3));
        reader.put(reportYear, new AnalysisDataReader.ReportData("2026-01", "2026-12", "CALC-1.0",
                Map.of("heatWeight", "0.5"), metrics));
    }

    private static ReportSnapshot snapshotOf(Map<String, ReportMetric> metrics) {
        return new ReportSnapshot("2025-01", "2025-12", "CALC-1.0", Map.of(), metrics);
    }
}
