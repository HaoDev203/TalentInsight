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
}
