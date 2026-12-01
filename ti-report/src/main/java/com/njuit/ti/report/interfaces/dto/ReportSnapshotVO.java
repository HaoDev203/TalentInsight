package com.njuit.ti.report.interfaces.dto;

import java.util.Map;

/**
 * 报告口径快照视图（`GET /report/{id}` 的 snapshot 段；plan 6.2；tasks 3.10.5）。
 *
 * <p>判据：含口径版本与数据范围（起止月份）。REQ-32「可追溯当时口径」、AC-39「次年查历史报告」
 * 全靠这份快照——口径改过后本快照不回写（D-17）。
 */
public record ReportSnapshotVO(
        String dataStartMonth,
        String dataEndMonth,
        String calculatorVersion,
        Map<String, String> paramValues,
        Map<String, Object> metrics) {
}
