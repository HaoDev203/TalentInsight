package com.njuit.ti.common.enums;

/**
 * 月度需求的有效期状态（spec 附录 B.5、db-design §6.2.1 {@code ck_mth_25}）。
 *
 * <p>用三值而不是布尔：spec B.5 的「是否在有效期内」写着「有效期未定义时**全为未判定**」，
 * 而布尔装不下「未判定」——只能默认成「否」，于是所有历史数据都会被当成已过期，
 * 趋势统计（BI-06）当场全空。三值列让「还没定有效期」与「算了但已过期」分得开。
 *
 * <p>OI-07 未裁决前默认取 {@link #UNDETERMINED}，**不得填默认有效期天数**。
 *
 * <p>对应 tasks 2.2.10。
 */
public enum ValidityState {

    VALID("有效期内"),
    EXPIRED("已过期"),
    UNDETERMINED("未判定");

    private final String code;

    ValidityState(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
