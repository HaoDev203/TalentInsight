package com.njuit.ti.analysis.domain.gap;

/**
 * 课程缺口分析的三态结论（tasks 3.11、SCN-07、REQ-27、AC-33/34/35、BI-09、BI-12）。
 *
 * <p><b>三态是业务状态，不是请求失败</b>：plan 6.2 明写「依据不足与 AI 不可用都返回 200 + status，
 * 不走 5xx」——它们是「分析跑完了，但没有可信结论」，与「请求参数非法」（40001）是两回事。
 * 用 HTTP 状态码表达会让前端把「依据不足」当成接口挂了。
 *
 * <p><b>为什么「无缺口」不是一个状态</b>：BI-12 的反面——空列表会被读成「我们什么都不缺」，
 * 而这恰恰是最需要看见缺口的时刻。「模型没给出方向」与「本校确实不缺」在响应体上长得一样
 * （都是空数组），业务含义却相反。故只有 {@link #INSUFFICIENT} 承载后者，系统不替学校宣告「不缺」。
 */
public enum GapStatus {

    /** 归纳成功：存在缺口方向（可能为空数组，但依据是充分的）。 */
    NORMAL("正常"),

    /** 依据不足：课程标签基线未维护，或可归纳的标签合计不足阈值。 */
    INSUFFICIENT("依据不足"),

    /** 模型不可用：超时 / 429 / 5xx / 非法 JSON，一律降级到此态，不向外抛异常。 */
    UNAVAILABLE("分析不可用");

    private final String label;

    GapStatus(String label) {
        this.label = label;
    }

    /** 中文标签，与 plan 6.2 的出参枚举逐字一致。 */
    public String label() {
        return label;
    }
}
