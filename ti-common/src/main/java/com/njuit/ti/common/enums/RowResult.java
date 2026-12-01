package com.njuit.ti.common.enums;

import java.util.Optional;

/**
 * 导入逐行结果（`db-design` §6.2.4 {@code imp_row_result.result}，`V1__init_schema.sql` 约束 {@code ck_impr_42}）。
 *
 * <p>两值与 {@code ck_impr_42} 逐字同值。<b>整表存成功行，不只存失败行</b>：成功行要指向入库后的
 * {@code post_id}，否则「19 行入库」无法逐行回溯到具体帖子，AC-02 的受理明细只有失败侧、
 * 对不上「总行数 = 成功 + 失败」。
 *
 * <p>类名不用 {@code Error}——叫 Error 就只装得下失败行，与上一条直接矛盾（tasks v4.14 已订正）。
 *
 * <p>对应 tasks 2.3.2。
 */
public enum RowResult {

    SUCCESS("成功"),
    FAILURE("失败");

    private final String code;

    RowResult(String code) {
        this.code = code;
    }

    /** DB 存储值，与 {@code ck_impr_42} 逐字一致。 */
    public String code() {
        return code;
    }

    /** 按 DB 存储值反查；未知取值返回空，由调用方决定拒绝还是兜底。 */
    public static Optional<RowResult> of(String code) {
        if (code == null) {
            return Optional.empty();
        }
        for (RowResult value : values()) {
            if (value.code.equals(code)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
