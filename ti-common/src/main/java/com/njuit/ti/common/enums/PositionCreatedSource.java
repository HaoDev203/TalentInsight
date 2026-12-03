package com.njuit.ti.common.enums;

/**
 * 标准岗位来源（spec 附录 B.2、db-design §6.2.1 {@code ck_std_10}）。
 *
 * <p>「系统基线」是随系统预置的标准岗位表，「人工新建」是运营期补录（D-06、D-11）。
 * 两者要能区分，否则无法回答「基线岗位被改动过没有」。
 *
 * <p>对应 tasks 2.2.3。
 */
public enum PositionCreatedSource {

    SYSTEM_BASELINE("系统基线"),
    MANUAL("人工新建");

    private final String code;

    PositionCreatedSource(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
    /** 按存储值反查（Phase 5 适配器读库时用，与 {@link IssueStatus#of(String)} 同形）。 */
    public static java.util.Optional<PositionCreatedSource> of(String code) {
        if (code == null) {
            return java.util.Optional.empty();
        }
        String trimmed = code.trim();
        for (PositionCreatedSource value : values()) {
            if (value.code.equals(trimmed)) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }
}
