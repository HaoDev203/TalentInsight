package com.njuit.ti.common.enums;

/**
 * 月度需求的人数计算状态（spec 附录 B.5、db-design §6.2.1 {@code ck_mth_23}）。
 *
 * <p>**两值，不是三态**：「未标注」不是它的取值——人数缺失由 {@code headcount = NULL} 表达，
 * 该状态只回答「算出来了没有」。两者联动由 {@code ck_mth_22} 守住：
 * {@code headcount IS NULL} 当且仅当本状态为「不可计算」。
 *
 * <p>对应 tasks 2.2.9。
 */
public enum HeadcountState {

    CALCULATED("已计算"),
    NOT_COMPUTABLE("不可计算");

    private final String code;

    HeadcountState(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
