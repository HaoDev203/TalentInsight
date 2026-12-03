package com.njuit.ti.common.enums;

/**
 * 职位归一方式（spec 附录 B.3、db-design §6.2.1 {@code ck_jt_12}）。
 *
 * <p>「系统建议采纳」表示人点了系统给出的建议，「人工指定」表示人自己选了另一个岗位。
 * 两者都算人工确认（{@code normalized_by} 必填），区别在于系统建议的采纳率——
 * 该比率用于评估归一建议的质量，故不能在入库时抹平。
 *
 * <p>对应 tasks 2.2.5。
 */
public enum NormalizeMode {

    SYSTEM_SUGGESTION("系统建议采纳"),
    MANUAL("人工指定");

    private final String code;

    NormalizeMode(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** 按存储值反查（Phase 5 适配器读库时用，与 {@link IssueStatus#of(String)} 同形）。 */
    public static java.util.Optional<NormalizeMode> of(String code) {
        if (code == null) {
            return java.util.Optional.empty();
        }
        String trimmed = code.trim();
        for (NormalizeMode value : values()) {
            if (value.code.equals(trimmed)) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }
}
