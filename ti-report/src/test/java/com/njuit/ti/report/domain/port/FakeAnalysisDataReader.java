package com.njuit.ti.report.domain.port;

import com.njuit.ti.report.domain.ReportMetric;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@link AnalysisDataReader} 的测试替身（tasks 2.5.2 精神，P-52 新增端口的配套）。
 *
 * <p>刻意返回**可变的内部数据**：用例在生成后改指标值，再断言已生成报告的数值不变，以此证明
 * 报告固化的是快照而非实时取数——这正是 AC-37「数据修正不改已生成报告」的可证伪形式。
 */
public final class FakeAnalysisDataReader implements AnalysisDataReader {

    private final Map<Integer, ReportData> dataByYear = new LinkedHashMap<>();

    public FakeAnalysisDataReader put(int year, ReportData data) {
        dataByYear.put(year, data);
        return this;
    }

    /** 模拟生成之后的数据修正：直接改指定年度某指标的值。 */
    public FakeAnalysisDataReader alterMetric(int year, String metricCode, double newValue) {
        ReportData current = dataByYear.get(year);
        Map<String, ReportMetric> changed = new LinkedHashMap<>(current.metrics());
        changed.put(metricCode, ReportMetric.of(newValue));
        dataByYear.put(year, new ReportData(current.dataStartMonth(), current.dataEndMonth(),
                current.calculatorVersion(), current.paramValues(), changed));
        return this;
    }

    @Override
    public ReportData load(int reportYear) {
        ReportData data = dataByYear.get(reportYear);
        if (data == null) {
            throw new IllegalStateException("测试未准备年度数据：" + reportYear);
        }
        return data;
    }

    /** 清空已备年度数据（{@code @SpringBootTest} 的上下文在测试类之间复用，必须能复位）。 */
    public FakeAnalysisDataReader clear() {
        dataByYear.clear();
        return this;
    }
}
