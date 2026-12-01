package com.njuit.ti.report.domain.repository;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.report.domain.AnnualReport;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * {@link AnnualReportRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>唯一键 `uk_report_year (report_year)`：同一年度只能一行（D-17）。**插入时才判冲突**；
 * 更新（id 非空）允许改同一年度，因为「重新生成」正是同一个年度换版本——这两件事
 * 在 AC-37 里是一条判据的两面（行数不变 + 版本递增），替身若一视同仁地拒，
 * 3.8.1 的用例就没法写。
 */
public final class InMemoryAnnualReportRepository implements AnnualReportRepository {

    private final Map<Integer, AnnualReport> rows = new LinkedHashMap<>();
    private long sequence = 0;

    @Override
    public Optional<AnnualReport> findByYear(int reportYear) {
        return Optional.ofNullable(rows.get(reportYear));
    }

    @Override
    public AnnualReport save(AnnualReport report) {
        if (report == null) {
            throw new IllegalArgumentException("年度报告不能为空");
        }
        if (report.id() == null) {
            if (rows.containsKey(report.reportYear())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "该年度报告已存在，应走重新生成而非新建（UK-31）：" + report.reportYear());
            }
            AnnualReport saved = new AnnualReport(++sequence, report.reportYear(), report.title(),
                    report.snapshot(), report.generatedBy());
            rows.put(saved.reportYear(), saved);
            return saved;
        }
        rows.put(report.reportYear(), report);
        return report;
    }

    /** 行数，供 AC-37 的「二次生成后行数不变」断言。 */
    public int size() {
        return rows.size();
    }

    /** 清空已存行与自增序号（{@code @SpringBootTest} 的上下文在测试类之间复用，必须能复位）。 */
    public InMemoryAnnualReportRepository clear() {
        rows.clear();
        sequence = 0;
        return this;
    }
}
