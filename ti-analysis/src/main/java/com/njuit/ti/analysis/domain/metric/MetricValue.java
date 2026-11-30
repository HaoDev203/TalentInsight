package com.njuit.ti.analysis.domain.metric;

/**
 * 指标值（plan §3.6 :336「值 + 变化量 + 变化类型 + 不可计算原因 + 口径版本」；§5.4 :696）。
 *
 * <p>两条不变式都在构造期强制，避免「事后忘了填」：</p>
 * <ul>
 *   <li><b>BI-12 不可计算显式</b>：{@code value == null} 时必须给出 {@code reason}。
 *       否则调用方无法区分「不可计算」与「值为 0」，用 0 代填会把缺失伪装成「没有变化」。</li>
 *   <li><b>BI-11 口径唯一</b>：{@code calculatorVersion} 必填，同一指标只能有一套口径，
 *       界面可展示版本以解决「同一数字不同人算出不同值」的争议。</li>
 * </ul>
 *
 * <p>指标值不落库（DC-08），只在内存与接口间传递。对应 tasks 2.1.7 / 2.1.8。</p>
 *
 * @param value             指标值；不可计算时为 {@code null}
 * @param delta             变化量；无变化口径时为 {@code null}
 * @param deltaType         变化类型；无变化口径时为 {@code null}
 * @param reason            不可计算原因；{@code value} 非空时可为 {@code null}
 * @param calculatorVersion 口径版本，必填
 */
public record MetricValue(
        Double value,
        Double delta,
        DeltaType deltaType,
        String reason,
        String calculatorVersion) {

    public MetricValue {
        if (calculatorVersion == null || calculatorVersion.isBlank()) {
            throw new IllegalArgumentException("calculatorVersion 必填：同一指标只能有一套口径（BI-11）");
        }
        if (value == null && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException("value 为 null 时必须给出 reason：不可计算要显式，禁止以 0 代填（BI-12）");
        }
    }
}
