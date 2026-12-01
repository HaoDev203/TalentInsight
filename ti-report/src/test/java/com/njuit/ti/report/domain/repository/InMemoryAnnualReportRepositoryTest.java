package com.njuit.ti.report.domain.repository;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.report.domain.AnnualReport;
import com.njuit.ti.report.domain.ReportSnapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.5.2：报告域内存替身的契约。
 *
 * <p>一条判据拆两面：插入同年度 → 40901（不能并列两份）；同一年度重新生成 → 行数不变、
 * 版本 +1、旧格式路径被清空（AC-37）。
 */
@DisplayName("2.5.2 报告域内存替身（一年一份 · 重生成不并列）")
class InMemoryAnnualReportRepositoryTest {

    @Test
    @DisplayName("同年度重复插入抛 40901（D-17 一年一份）")
    void duplicateYearRejected() {
        InMemoryAnnualReportRepository repository = new InMemoryAnnualReportRepository();
        repository.save(report(2026));

        assertThatThrownBy(() -> repository.save(report(2026)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("重新生成：行数不变、版本 +1、旧路径清空")
    void reissueKeepsSingleRow() {
        InMemoryAnnualReportRepository repository = new InMemoryAnnualReportRepository();
        AnnualReport saved = repository.save(report(2026));
        saved.attachPdf("/data/report/2026-v1.pdf");

        saved.reissue(new ReportSnapshot("2026-01", "2026-12", "CALC-1.1", Map.of()));
        repository.save(saved);

        AnnualReport reloaded = repository.findByYear(2026).orElseThrow();
        assertThat(repository.size()).isEqualTo(1);
        assertThat(reloaded.reportVersion()).isEqualTo(2);
        assertThat(reloaded.pdfPath()).isNull();
        assertThat(reloaded.snapshot().calculatorVersion()).isEqualTo("CALC-1.1");
    }

    private static AnnualReport report(int year) {
        return new AnnualReport(null, year, year + " 年度专业人才需求分析报告",
                new ReportSnapshot(year + "-01", year + "-12", "CALC-1.0", Map.of()), 9L);
    }
}
