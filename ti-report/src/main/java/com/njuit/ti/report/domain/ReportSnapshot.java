package com.njuit.ti.report.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 报告口径快照（`annual_report.snapshot_meta` 的领域投影；REQ-32、{@code CK-66}）。
 *
 * <p>存的是**生成当时**的口径：数据起止月份、口径版本（{@code calculatorVersion}）、关键参数取值。
 * 三样缺一不可——审计问「去年这份报告怎么算的」，答案只能来自这里：
 * 口径改过之后 {@code annual_report} 不再回写历史行（D-17 一年一份、当时口径），
 * 若快照本身可缺项，历史报告就永远说不清是按哪版口径出的。
 *
 * <p>月份用 {@code YYYY-MM} 字符串而不是 {@code ti-analysis} 的 {@code MonthPeriod}：
 * 跨业务模块引用领域类会撞 ArchUnit「业务模块零引用」门禁，}而报告侧只需要格式与先后比较。
 *
 * <p>对应 tasks 2.3.12。
 */
public final class ReportSnapshot {

    /** 严格 {@code YYYY-MM}：月份补零（{@code 2026-1} 与 {@code 2026-01} 排序结果不同）。 */
    private static final String MONTH_PATTERN = "\\d{4}-(0[1-9]|1[0-2])";

    private final String dataStartMonth;
    private final String dataEndMonth;
    private final String calculatorVersion;
    private final Map<String, String> paramValues;
    private final Map<String, ReportMetric> metrics;

    /**
     * @param calculatorVersion 口径版本，如 {@code CALC-1.0}；口径调整时递增，旧值随历史报告固化
     * @param paramValues       生成时用到的参数取值（热度权重等）；可为空集合，不可为 null
     */
    public ReportSnapshot(String dataStartMonth, String dataEndMonth,
                          String calculatorVersion, Map<String, String> paramValues) {
        this(dataStartMonth, dataEndMonth, calculatorVersion, paramValues, Map.of());
    }

    /**
     * 带固化指标值的快照（REQ-31/32、AC-38；P-52）。
     *
     * <p>指标值随快照一起冻结，是「后续修正不改已生成报告」（AC-37）与「三格式同一数值」
     * （AC-38）的共同载体。进程内固化即可——落库形态由 Phase 5 的 Mapper 决定，本类不碰 DDL。
     */
    public ReportSnapshot(String dataStartMonth, String dataEndMonth, String calculatorVersion,
                          Map<String, String> paramValues, Map<String, ReportMetric> metrics) {
        this.dataStartMonth = requireMonth(dataStartMonth, "数据起始月份");
        this.dataEndMonth = requireMonth(dataEndMonth, "数据结束月份");
        if (dataStartMonth.trim().compareTo(dataEndMonth.trim()) > 0) {
            throw new IllegalArgumentException(
                    "数据起始月份不得晚于结束月份：" + dataStartMonth + " > " + dataEndMonth);
        }
        this.calculatorVersion = requireText(calculatorVersion, "口径版本不能为空（CK-66）");
        this.paramValues = Collections.unmodifiableMap(
                paramValues == null ? Map.of() : new LinkedHashMap<>(paramValues));
        this.metrics = Collections.unmodifiableMap(
                metrics == null ? Map.of() : new LinkedHashMap<>(metrics));
    }

    public String dataStartMonth() {
        return dataStartMonth;
    }

    public String dataEndMonth() {
        return dataEndMonth;
    }

    public String calculatorVersion() {
        return calculatorVersion;
    }

    public Map<String, String> paramValues() {
        return paramValues;
    }

    public Map<String, ReportMetric> metrics() {
        return metrics;
    }

    private static String requireMonth(String value, String label) {
        String text = requireText(value, label + "不能为空");
        if (!text.matches(MONTH_PATTERN)) {
            throw new IllegalArgumentException(label + "必须为 YYYY-MM，实际 " + text);
        }
        return text;
    }

    private static String requireText(String value, String message) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }
}
