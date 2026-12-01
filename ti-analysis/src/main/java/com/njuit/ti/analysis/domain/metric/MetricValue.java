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

    /**
     * 「不可计算」的构造入口：{@code value} 为空，只带原因。
     *
     * <p>供批量取数在**单项失败**时降级使用（tasks 3.3.4）：某一项取数或计算抛异常，
     * 不能因此让整屏报错，但也不能填 0——0 是「真实的 0 个岗位」，与「没算出来」是两个结论。
     *
     * <p>不提供「无原因」的重载：没有原因的不可计算，调用方无法排障。
     *
     * @param reason 不可计算原因，不可为空
     */
    public static MetricValue uncomputable(String reason) {
        return new MetricValue(null, null, null, reason, MetricCalculator.CALCULATOR_VERSION);
    }
}
