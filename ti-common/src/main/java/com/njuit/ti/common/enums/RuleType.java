package com.njuit.ti.common.enums;

/**
 * 规则类型（`db-design` §6.2.6 {@code dq_rule.rule_type}，约束 {@code ck_dqr_43}）。
 *
 * <p>四值 = 三类检测 + 「清洗」。第四值不是检测的一种，而是「检测到之后怎么改」：
 * 检测类规则只产出问题行（{@code dq_issue}），清洗类规则还带 {@code action} 与 {@code replacement}。
 * 两件事共用一张表、靠本枚举分叉（REQ-06 与 REQ-07 在数据模型上不分家）。
 *
 * <p>对应 tasks 2.3.8。
 */
public enum RuleType {

    MISSING("缺失"),
    DUPLICATE("重复"),
    ABNORMAL("异常"),
    CLEANING("清洗");

    private final String code;

    RuleType(String code) {
        this.code = code;
    }

    /** DB 存储值，与 {@code ck_dqr_43} 逐字一致。 */
    public String code() {
        return code;
    }

    /** 是否清洗类规则：只有它需要 {@code action} 与可能的 {@code replacement}。 */
    public boolean isCleaning() {
        return this == CLEANING;
    }

    /** 按存储值反查（Phase 5 适配器读库时用，与 {@link IssueStatus#of(String)} 同形）。 */
    public static java.util.Optional<RuleType> of(String code) {
        if (code == null) {
            return java.util.Optional.empty();
        }
        String trimmed = code.trim();
        for (RuleType value : values()) {
            if (value.code.equals(trimmed)) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }
}
