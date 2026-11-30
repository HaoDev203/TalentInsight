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
}
