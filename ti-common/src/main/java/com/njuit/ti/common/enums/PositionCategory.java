package com.njuit.ti.common.enums;

/**
 * 岗位产业分类三值（spec :87 术语表「产业分类：软件研发 / 数据与 AI / 测试运维」；:759 AS-06）。
 *
 * <p>AS-06 明确「不设其他类」——三类之外不再兜底，否则趋势图（MET-06）会被「其他」稀释。
 * 对应 tasks 2.1.3 / 2.1.4。</p>
 */
public enum PositionCategory {

    SOFTWARE("软件研发"),
    DATA_AI("数据与 AI"),
    TEST_OPS("测试运维");

    private final String code;

    PositionCategory(String code) {
        this.code = code;
    }

    public String code() {
        return code;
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
