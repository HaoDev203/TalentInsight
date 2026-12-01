package com.njuit.ti.report.application;

import com.njuit.ti.common.enums.ReportState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.report.domain.AnnualReport;
import com.njuit.ti.report.domain.ReportMetric;
import com.njuit.ti.report.domain.ReportSnapshot;
import com.njuit.ti.report.domain.port.FakeReportExporter;
import com.njuit.ti.report.domain.port.ReportExporter;
import com.njuit.ti.report.domain.repository.AnnualReportRepository;
import com.njuit.ti.report.domain.repository.InMemoryAnnualReportRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 3.8.3：年度报告查询与三格式导出（SCN-08、REQ-31/32、AC-38/AC-39、BI-11）。
 *
 * <p>核心是「查询只读快照，不回算」（3.8.4 判据）：三格式导出都从同一份已冻结快照取数，因此
 * 抽同一指标必得同一数值（AC-38，如 347/1000/98.3）；历史报告可反查当时口径版本（AC-39）。
 * 归档记录只读——服务不提供任何编辑入口，聚合的归档冻结由 2.3.11 已验，此处断言无 edit 路径。
 */
@DisplayName("3.8.3 年度报告查询服务（REQ-31/32 · AC-38/39）")
class ReportQueryServiceTest {

    private final AnnualReportRepository repository = new InMemoryAnnualReportRepository();
    private final FakeReportExporter exporter = new FakeReportExporter();
    private final ReportQueryService service = new ReportQueryService(repository, exporter);

    @Test
    @DisplayName("三格式导出成功，抽同一指标数值一致（AC-38）")
    void threeFormatsShareSameMetricValues() {
        repository.save(report(2026, 2, snapshot()));

        Map<ReportExporter.Format, ReportExporter.ExportResult> results = service.exportAll(2026);

        assertThat(results).containsOnlyKeys(ReportExporter.Format.DOCX,
                ReportExporter.Format.PDF, ReportExporter.Format.XLSX);
        assertThat(results.values()).allSatisfy(r ->
                assertThat(r.metrics()).containsEntry("MET-01", ReportMetric.of(347.0)));
        // 三格式同源：同一个快照对象传给导出器，数值一致是结构保证而非逐格式对拍
        assertThat(exporter.callCount()).isEqualTo(3);
        assertThat(exporter.allFromSameSnapshot()).isTrue();
    }

    @Test
    @DisplayName("次年查历史报告：口径版本与数据范围可追溯（AC-39）")
    void nextYearCanReadHistoryWithFrozenVersion() {
        repository.save(report(2026, 1, snapshot()));

        AnnualReport historical = service.findByYear(2026);

        assertThat(historical.snapshot().calculatorVersion()).isEqualTo("CALC-1.0");
        assertThat(historical.snapshot().dataStartMonth()).isEqualTo("2026-01");
        assertThat(historical.snapshot().dataEndMonth()).isEqualTo("2026-12");
        assertThat(historical.snapshot().metrics()).containsEntry("MET-01", ReportMetric.of(347.0));
    }

    @Test
    @DisplayName("查询只读快照：不回算，数值与入库时逐字一致")
    void queryDoesNotRecalculate() {
        AnnualReport saved = repository.save(report(2026, 1, snapshot()));
        ReportSnapshot frozen = saved.snapshot();

        AnnualReport queried = service.findByYear(2026);

        assertThat(queried.snapshot()).isSameAs(frozen);
        assertThat(queried.snapshot().metrics()).isEqualTo(frozen.metrics());
    }

    @Test
    @DisplayName("归档记录不可编辑：服务无改入口，再归档由聚合拒绝")
    void archivedReportIsReadOnly() {
        AnnualReport report = report(2026, 1, snapshot());
        report.archive(LocalDateTime.of(2027, 1, 15, 10, 0));
        repository.save(report);

        // 查询与导出仍可用（只读）
        assertThat(service.findByYear(2026).isArchived()).isTrue();
        assertThat(service.exportAll(2026)).hasSize(3);
        // 但聚合层面不可再归档（2.3.11 已验，此处确认服务没有绕开它的后门）
        assertThatThrownBy(() -> report.archive(LocalDateTime.now()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("不存在的年度：40401，不静默返回空报告")
    void unknownYearRejected() {
        assertThatThrownBy(() -> service.findByYear(1999))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NOT_FOUND);
        assertThatThrownBy(() -> service.exportAll(1999))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("未生成的报告不可导出（40901 状态冲突）")
    void generatingReportCannotExport() {
        AnnualReport report = new AnnualReport(null, 2026, "报告", snapshot(), 9L); // GENERATING
        repository.save(report);

        assertThatThrownBy(() -> service.exportAll(2026))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.STATE_CONFLICT);
    }

    /** 构造一份已生成、已入库的报告（替身在 id 为空时重建，故须先存再转状态再存）。 */
    private AnnualReport report(int year, int version, ReportSnapshot snapshot) {
        AnnualReport report = new AnnualReport(null, year, year + " 年度报告", snapshot, 9L);
        for (int i = 1; i < version; i++) {
            report.reissue(snapshot);
        }
        AnnualReport saved = repository.save(report);
        saved.transitTo(ReportState.GENERATED);
        return repository.save(saved);
    }

    private static ReportSnapshot snapshot() {
        return new ReportSnapshot("2026-01", "2026-12", "CALC-1.0", Map.of(),
                Map.of("MET-01", ReportMetric.of(347.0), "MET-07", ReportMetric.of(98.3)));
    }
}
