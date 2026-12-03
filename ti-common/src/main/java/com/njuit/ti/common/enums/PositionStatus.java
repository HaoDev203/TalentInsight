package com.njuit.ti.common.enums;

/**
 * 标准岗位状态（spec 附录 B.2、db-design §6.2.1 {@code ck_std_09}）。
 *
 * <p>停用岗不参与排行，历史数据仍可查——所以是「软停用」而非删除。
 *
 * <p>对应 tasks 2.2.3。
 */
public enum PositionStatus {

    ACTIVE("启用"),
    DISABLED("停用");

    private final String code;

    PositionStatus(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
    /** 按存储值反查（Phase 5 适配器读库时用，与 {@link IssueStatus#of(String)} 同形）。 */
    public static java.util.Optional<PositionStatus> of(String code) {
        if (code == null) {
            return java.util.Optional.empty();
        }
        String trimmed = code.trim();
        for (PositionStatus value : values()) {
            if (value.code.equals(trimmed)) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }
}
