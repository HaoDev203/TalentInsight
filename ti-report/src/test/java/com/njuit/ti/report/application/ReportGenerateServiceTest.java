package com.njuit.ti.report.application;

import com.njuit.ti.common.enums.ReportState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.report.domain.AnnualReport;
import com.njuit.ti.report.domain.ReportMetric;
import com.njuit.ti.report.domain.ReportSnapshot;
import com.njuit.ti.report.domain.port.AnalysisDataReader;
import com.njuit.ti.report.domain.port.FakeAnalysisDataReader;
import com.njuit.ti.report.domain.repository.AnnualReportRepository;
import com.njuit.ti.report.domain.repository.InMemoryAnnualReportRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 3.8.1：年度报告生成（SCN-08、REQ-30、AC-37、D-17）。
 *
 * <p>本类验证的是**服务编排**，不是领域状态机（2.3.11/2.3.12 已验）：
 * ① 一年一份——二次生成走 reissue、版本 +1、表行数不变（AC-37）；
 * ② 生成时固化取数快照，数据源事后修正不改已生成报告（AC-37 后半句）；
 * ③ 数据不完整（存在不可计算指标）标 `INCOMPLETE`，不静默输出（spec SCN-08 异常场景）；
 * ④ 返回 taskId 供异步轮询——真正的 MQ 投递与导出留 Phase 5（同 P-49 的边界）。
 */
@DisplayName("3.8.1 年度报告生成服务（REQ-30 · AC-37）")
class ReportGenerateServiceTest {

    private final AnnualReportRepository repository = new InMemoryAnnualReportRepository();
    private final FakeAnalysisDataReader reader = new FakeAnalysisDataReader();
    private final ReportGenerateService service = new ReportGenerateService(repository, reader);

    @Test
    @DisplayName("首次生成：固化取数与口径，返回 taskId，状态已生成")
    void firstGenerateFreezesSnapshotAndReturnsTaskId() {
        prepare(2026, Map.of("MET-01", ReportMetric.of(347.0), "MET-07", ReportMetric.of(98.3)));

        ReportGenerateService.GenerateResult result = service.generate(2026, 9L);

        assertThat(result.taskId()).isNotBlank();
        assertThat(result.reportYear()).isEqualTo(2026);
        AnnualReport report = repository.findByYear(2026).orElseThrow();
        assertThat(report.status()).isEqualTo(ReportState.GENERATED);
        assertThat(report.reportVersion()).isEqualTo(1);
        assertThat(report.snapshot().calculatorVersion()).isEqualTo("CALC-1.0");
        assertThat(report.snapshot().metrics()).containsEntry("MET-01", ReportMetric.of(347.0));
    }

    @Test
    @DisplayName("二次生成：版本 +1、行数不变、换快照（AC-37）")
    void reissueKeepsOneRowAndBumpsVersion() {
        prepare(2026, Map.of("MET-01", ReportMetric.of(347.0)));
        service.generate(2026, 9L);

        ReportGenerateService.GenerateResult again = service.generate(2026, 9L);

        AnnualReport report = repository.findByYear(2026).orElseThrow();
        assertThat(((InMemoryAnnualReportRepository) repository).size()).isEqualTo(1);
        assertThat(report.reportVersion()).isEqualTo(2);
        assertThat(again.reportVersion()).isEqualTo(2);
    }

    @Test
    @DisplayName("数据事后修正：已生成报告数值不变（AC-37 后半句）")
    void laterDataChangeDoesNotRewriteReport() {
        prepare(2026, Map.of("MET-01", ReportMetric.of(347.0)));
        service.generate(2026, 9L);

        reader.alterMetric(2026, "MET-01", 999.0);

        AnnualReport report = repository.findByYear(2026).orElseThrow();
        assertThat(report.snapshot().metrics().get("MET-01").value()).isEqualTo(347.0);
    }

    @Test
    @DisplayName("口径版本与参数取值随快照固化，可追溯当时口径（AC-39）")
    void calculatorVersionFrozen() {
        prepare(2026, Map.of("MET-01", ReportMetric.of(347.0)));

        service.generate(2026, 9L);

        ReportSnapshot snapshot = repository.findByYear(2026).orElseThrow().snapshot();
        assertThat(snapshot.calculatorVersion()).isEqualTo("CALC-1.0");
        assertThat(snapshot.paramValues()).containsEntry("met07.weight.freq", "0.5");
    }

    @Test
    @DisplayName("存在不可计算指标：标数据不完整，不用 0 冒充（BI-12）")
    void uncomputableMetricMarksIncomplete() {
        Map<String, ReportMetric> metrics = new LinkedHashMap<>();
        metrics.put("MET-01", ReportMetric.of(347.0));
        metrics.put("MET-08", ReportMetric.uncomputable("区域最小值为 0，倍数不可计算"));
        reader.put(2026, new AnalysisDataReader.ReportData("2026-01", "2026-12", "CALC-1.0", Map.of(), metrics));

        service.generate(2026, 9L);

        AnnualReport report = repository.findByYear(2026).orElseThrow();
        assertThat(report.status()).isEqualTo(ReportState.INCOMPLETE);
        assertThat(report.snapshot().metrics().get("MET-08").isUncomputable()).isTrue();
    }

    @Test
    @DisplayName("数据范围非法（起月晚于止月）：取数方违约，显式失败不静默")
    void illegalDataRangeRejected() {
        reader.put(2026, new AnalysisDataReader.ReportData("2026-12", "2026-01", "CALC-1.0", Map.of(), Map.of()));

        assertThatThrownBy(() -> service.generate(2026, 9L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不得晚于");
    }

    @Test
    @DisplayName("归档后的报告不可重新生成（40901）")
    void archivedReportCannotBeRegenerated() {
        prepare(2026, Map.of("MET-01", ReportMetric.of(347.0)));
        service.generate(2026, 9L);
        AnnualReport report = repository.findByYear(2026).orElseThrow();
        report.archive(LocalDateTime.of(2027, 1, 15, 10, 0));
        repository.save(report);

        assertThatThrownBy(() -> service.generate(2026, 10L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.STATE_CONFLICT);
    }

    private void prepare(int year, Map<String, ReportMetric> metrics) {
        reader.put(year, new AnalysisDataReader.ReportData(
                year + "-01", year + "-12", "CALC-1.0", Map.of("met07.weight.freq", "0.5"), metrics));
    }
}
