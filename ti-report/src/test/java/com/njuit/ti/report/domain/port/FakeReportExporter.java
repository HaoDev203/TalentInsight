package com.njuit.ti.report.domain.port;

import com.njuit.ti.report.domain.ReportMetric;
import com.njuit.ti.report.domain.ReportSnapshot;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@link ReportExporter} 的测试替身。导出结果直接取快照的指标值——真实导出器（Phase 5）会以
 * 模板渲染这些内容，替身保留「同源快照」这一可验核心即可。记录每次收到的快照引用，供断言
 * 三格式拿到的是同一个对象。
 */
public final class FakeReportExporter implements ReportExporter {

    private final List<ReportSnapshot> received = new ArrayList<>();

    @Override
    public ExportResult export(ReportSnapshot snapshot, Format format) {
        received.add(snapshot);
        return new ExportResult(format, snapshot.metrics(),
                "/data/report/fake." + format.name().toLowerCase(Locale.ROOT));
    }

    public int callCount() {
        return received.size();
    }

    public boolean allFromSameSnapshot() {
        if (received.isEmpty()) {
            return false;
        }
        ReportSnapshot first = received.get(0);
        return received.stream().allMatch(s -> s == first);
    }
}
