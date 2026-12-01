package com.njuit.ti.report.interfaces.dto;

import com.njuit.ti.report.domain.ReportMetric;
import com.njuit.ti.report.domain.ReportSnapshot;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 报告口径快照视图（`GET /report/{reportYear}` 的 snapshot 段；plan 6.2；tasks 3.10.5、4.6.2）。
 *
 * <p>判据：含口径版本与数据范围（起止月份）。REQ-32「可追溯当时口径」、AC-39「次年查历史报告」
 * 全靠这份快照——口径改过后本快照不回写（D-17）。
 */
public record ReportSnapshotVO(
        String dataStartMonth,
        String dataEndMonth,
        String calculatorVersion,
        Map<String, String> paramValues,
        Map<String, MetricVO> metrics) {

    /**
     * 一项指标值。
     *
     * <p>单独一个类型而不是把领域 `ReportMetric` 直接塞进响应：领域记录将来加字段（比如固化 delta）
     * 会自动出现在接口上，前端类型就得跟着改，而接口契约不该由领域重构驱动。
     */
    public record MetricVO(Double value, String reason) {

        static MetricVO of(ReportMetric metric) {
            return new MetricVO(metric.value(), metric.reason());
        }
    }

    public static ReportSnapshotVO of(ReportSnapshot snapshot) {
        Map<String, MetricVO> metrics = new LinkedHashMap<>();
        snapshot.metrics().forEach((code, metric) -> metrics.put(code, MetricVO.of(metric)));
        return new ReportSnapshotVO(snapshot.dataStartMonth(), snapshot.dataEndMonth(),
                snapshot.calculatorVersion(), snapshot.paramValues(), metrics);
    }
}
