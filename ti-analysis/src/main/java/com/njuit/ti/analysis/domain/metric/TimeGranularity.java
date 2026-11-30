package com.njuit.ti.analysis.domain.metric;

/**
 * 时间粒度（spec MET-01 :352「折线时间粒度：选季度则按天、选年度则按月」）。
 *
 * <p>粒度只决定「展开成哪些点」，展开逻辑集中在 {@link MonthPeriod#expandBy(TimeGranularity)}，
 * 服务层不得重复拼日期（tasks 2.1.10 判据）。</p>
 *
 * <p>对应 tasks 2.1.9 / 2.1.10。</p>
 */
public enum TimeGranularity {

    QUARTER("季度"),
    YEAR("年度");

    private final String code;

    TimeGranularity(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
