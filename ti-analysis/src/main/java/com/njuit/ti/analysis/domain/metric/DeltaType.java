package com.njuit.ti.analysis.domain.metric;

/**
 * 指标变化类型（plan §5.4 :696「deltaType(同比/环比/PP)」；spec MET-01 同比、MET-03 PP）。
 *
 * <p>只有三种：同比、环比、百分点（PP，专用于占比类指标如 MET-03）。不设「其他」——
 * 变化类型是封闭集合，多一个值就会让前端无法判定如何渲染（tasks 2.1.7 判据）。</p>
 *
 * <p>对应 tasks 2.1.7 / 2.1.8。</p>
 */
public enum DeltaType {

    YOY("同比"),
    CHAIN("环比"),
    PP("PP");

    private final String code;

    DeltaType(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
