package com.njuit.ti.common.enums;

import java.util.List;

/**
 * 岗位产业分类四值（spec :87 术语表「产业分类」；:791 AS-06；v3.19 起四值）。
 *
 * <p><b>三个产业类 + 一个归一兜底类</b>：软件研发 / 数据与 AI / 测试运维 是产业口径，
 * {@link #OTHER}（其他）不是第四类产业，而是「已明确判定不属于前三类」的显式值——
 * 它让投放不进前三类的岗能落到一个标准岗位上，否则这些岗只能永远停在「未归一」
 * （BI-04 的待归一区会无限堆积）。因此「其他」<b>不进</b> MET-06 的三类趋势
 * （画进去会把趋势稀释成一根没有产业含义的柱），也<b>不</b>计入 MET-10 的软件相关分子
 * ——用 {@link #industryValues()} 取前三类，别直接遍历 {@link #values()}。</p>
 *
 * <p><b>它不是兜底值</b>：2.1.4 禁的是用枚举兜住「不知道」（会把未判定伪装成已判定）；
 * {@link #of(String)} 对未知字符串仍返回 {@code empty}，绝不静默落 {@link #OTHER}。
 * 对应 tasks 2.1.3 / 2.1.4 / 1.3.17。</p>
 */
public enum PositionCategory {

    SOFTWARE("软件研发"),
    DATA_AI("数据与 AI"),
    TEST_OPS("测试运维"),
    /** 归一兜底类：已判定为不属于前三类（v3.19，spec AS-06）。 */
    OTHER("其他");

    /** 三个产业类（AS-06）：MET-06 趋势与 MET-10 分子只认这一组，不含 {@link #OTHER}。 */
    private static final List<PositionCategory> INDUSTRY =
            List.of(SOFTWARE, DATA_AI, TEST_OPS);

    private final String code;

    PositionCategory(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /**
     * 三个产业类，按趋势图的绘制顺序。
     *
     * <p>遍历 {@link #values()} 求和会把「其他」一并加进去——MET-06 的总量与
     * MET-10 的分子都必须走本方法（spec v3.19 的两处口径）。
     */
    public static List<PositionCategory> industryValues() {
        return INDUSTRY;
    }

    /** 按存储值反查（Phase 5 适配器读库时用，与 {@link IssueStatus#of(String)} 同形）。 */
    public static java.util.Optional<PositionCategory> of(String code) {
        if (code == null) {
            return java.util.Optional.empty();
        }
        String trimmed = code.trim();
        for (PositionCategory value : values()) {
            if (value.code.equals(trimmed)) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }
}
