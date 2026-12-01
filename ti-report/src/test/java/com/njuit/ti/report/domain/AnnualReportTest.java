package com.njuit.ti.report.domain;

import com.njuit.ti.common.enums.ReportState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.3.11：{@code (年度)} 唯一、快照元数据（起止月份 + 口径版本）必填、归档后不可改。
 *
 * <p>「归档」不是第五个状态：{@code CK-67} 只有四态（生成中 / 已生成 / 数据不完整 / 失败），
 * 归档只是 {@code archived_at} 时间戳。把它做成状态值会直接违反 DDL 约束，也会让
 * 「已生成且已归档」这种同时成立的事实无处表达（v4.16 的 C7 订正）。
 *
 * <p>归档后冻结的是**所有**修改入口：重新生成（版本 +1、换口径）、挂文件、改状态。只冻结其中一个，
 * 归档就只是「界面上不让点」，接口层仍能改——年度报告一旦能被回写，D-17 的「一年一份、当时口径」
 * 就失去了可审计性。
 */
@DisplayName("2.3.11 年度报告（annual_report · CK-65/66/67 · REQ-30/32 · D-17）")
class AnnualReportTest {

    @Test
    @DisplayName("快照元数据必填：起止月份与口径版本缺一不可构造（CK-66）")
    void snapshotMetaIsMandatory() {
        assertThatThrownBy(() -> snapshot("2026-01", "2026-12", "  "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AnnualReport(null, 2026, "2026 年度人才需求分析报告", null, 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(report().snapshot().calculatorVersion()).isEqualTo("CALC-1.0");
        assertThat(report().reportVersion()).isEqualTo(1);
        assertThat(report().status()).isEqualTo(ReportState.GENERATING);
    }

    @Test
    @DisplayName("起止月份必须是 YYYY-MM 且起 ≤ 止（CK-21）")
    void periodFormatAndOrder() {
        assertThatThrownBy(() -> snapshot("2026-13", "2026-12", "CALC-1.0"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> snapshot("2026-1", "2026-12", "CALC-1.0"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> snapshot("2026-12", "2026-01", "CALC-1.0"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(snapshot("2026-01", "2026-01", "CALC-1.0").dataEndMonth()).isEqualTo("2026-01");
    }

    @Test
    @DisplayName("重新生成版本 +1、换上新的口径快照，旧口径不被回写")
    void regenerateBumpsVersionAndSwapsSnapshot() {
        AnnualReport report = report();
        report.transitTo(ReportState.GENERATED);
        report.attachDocx("/report/2026/r1.docx");
        report.reissue(snapshot("2026-01", "2026-12", "CALC-2.0"));

        assertThat(report.reportVersion()).isEqualTo(2);
        assertThat(report.snapshot().calculatorVersion()).isEqualTo("CALC-2.0");
        assertThat(report.status()).isEqualTo(ReportState.GENERATING);
        // 上一版的路径不再代表当前版本，重新生成时清空，避免下载到旧文件
        assertThat(report.docxPath()).isNull();
    }

    @Test
    @DisplayName("归档（archivedAt 非空）后任何修改入口都抛 IllegalStateException")
    void archiveFreezesEverything() {
        AnnualReport report = report();
        report.transitTo(ReportState.GENERATED);
        report.attachDocx("/report/2026/r1.docx");
        report.archive(LocalDateTime.of(2027, 1, 10, 9, 0));

        assertThat(report.isArchived()).isTrue();
        assertThatThrownBy(() -> report.attachDocx("/report/2026/r2.docx"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> report.transitTo(ReportState.GENERATING))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> report.reissue(snapshot("2026-01", "2026-12", "CALC-2.0")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(report.docxPath()).isEqualTo("/report/2026/r1.docx");
    }

    @Test
    @DisplayName("三格式各一列，独立挂载、独立为空")
    void threeFormatsAreSeparateColumns() {
        AnnualReport report = report();
        report.transitTo(ReportState.GENERATED);
        report.attachPdf("/report/2026/r1.pdf");

        assertThat(report.pdfPath()).isEqualTo("/report/2026/r1.pdf");
        assertThat(report.docxPath()).isNull();
        assertThat(report.xlsxPath()).isNull();
    }

    @Test
    @DisplayName("数据不完整是状态而不是「失败」：仍可导出但须标注（spec SCN-08）")
    void incompleteIsItsOwnState() {
        AnnualReport report = report();
        report.transitTo(ReportState.INCOMPLETE);
        assertThat(report.status()).isEqualTo(ReportState.INCOMPLETE);
        // 数据不完整可回到生成中重跑，不是终态
        report.transitTo(ReportState.GENERATING);
        assertThat(report.status()).isEqualTo(ReportState.GENERATING);
    }

    static ReportSnapshot snapshot(String start, String end, String calcVersion) {
        return new ReportSnapshot(start, end, calcVersion, Map.of("hotWeight", "0.4"));
    }

    static AnnualReport report() {
        return new AnnualReport(null, 2026, "2026 年度人才需求分析报告",
                snapshot("2026-01", "2026-12", "CALC-1.0"), 1L);
    }
}
