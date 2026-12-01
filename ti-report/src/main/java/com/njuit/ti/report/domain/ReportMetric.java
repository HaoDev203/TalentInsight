package com.njuit.ti.report.domain;

/**
 * 报告快照里固化的一项指标值（REQ-31/32、AC-38、BI-11/12；P-52 从 3.8 任务反推）。
 *
 * <p>报告不是重新算指标，而是把 analysis 在生成当时算出的值**原样固化**：这样后续数据修正
 * 不会改动已生成报告（AC-37）。一项指标只留 value + reason 两样——delta / deltaType 属看板
 * 展示态，报告只需数值本身做留痕与三格式一致性比对。
 *
 * <p><b>不可计算显式</b>（BI-12）：{@code value == null} 时必须给 reason，禁止以 0 代填。
 * 生成服务据此把报告标为「数据不完整」，而不是静默输出一份看着正常、实则缺项的报告。
 *
 * @param value  指标值；不可计算时为 {@code null}
 * @param reason 不可计算原因；有值时为 {@code null}
 */
public record ReportMetric(Double value, String reason) {

    public ReportMetric {
        if (value == null && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException("指标不可计算时必须给出原因，禁止以 0 代填（BI-12）");
        }
    }

    public boolean isUncomputable() {
        return value == null;
    }

    public static ReportMetric of(double value) {
        return new ReportMetric(value, null);
    }

    public static ReportMetric uncomputable(String reason) {
        return new ReportMetric(null, reason);
    }
}
