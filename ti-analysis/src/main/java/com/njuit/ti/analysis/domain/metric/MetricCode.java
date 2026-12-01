package com.njuit.ti.analysis.domain.metric;

/**
 * 看板指标编码（spec :346「MET-01~04、MET-06~10 共 9 项；MET-05 已于 v2.0 删除」）。
 *
 * <p>枚举名用 {@code MET_xx}、{@code code()} 用 {@code MET-xx}，与 spec 编号一一对应；
 * <b>不含 MET-05</b>——它随 SCN-05 预测场景一并裁撤，若凭「1~10 连续」补齐就会多出一个
 * 没有算法依据的指标（tasks 2.1.8 判据）。取值不依赖 {@code ordinal()}。</p>
 *
 * <p>对应 tasks 2.1.7 / 2.1.8。</p>
 */
public enum MetricCode {

    MET_01("MET-01"),
    MET_02("MET-02"),
    MET_03("MET-03"),
    MET_04("MET-04"),
    MET_06("MET-06"),
    MET_07("MET-07"),
    MET_08("MET-08"),
    MET_09("MET-09"),
    MET_10("MET-10");

    private final String code;

    MetricCode(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /**
     * 按对外编码反查（`MET-01` 形式；tasks 4.4.1 的 `{metricCode}` 路径参数与 `metricCodes` CSV）。
     *
     * <p>查不到返回空而不抛异常：未知编码是请求侧问题，由接口层翻成 40401 并回显原值
     * （plan 6.2 的「指标编码不存在」是 404，不是 400——它是路径里的资源标识）。
     */
    public static java.util.Optional<MetricCode> of(String code) {
        if (code == null) {
            return java.util.Optional.empty();
        }
        String trimmed = code.trim();
        for (MetricCode value : values()) {
            if (value.code.equalsIgnoreCase(trimmed) || value.name().equalsIgnoreCase(trimmed)) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }
}
