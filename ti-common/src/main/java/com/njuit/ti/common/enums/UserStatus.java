package com.njuit.ti.common.enums;

import java.util.Optional;

/**
 * 账号状态（`db-design` §6.2.7 {@code sys_user.status}，约束 {@code ck_user_70}；REQ-33）。
 *
 * <p><b>两值即「停用」，没有第三值「删除」</b>：账号不物理删除（{@code sys_user} 只有
 * {@code is_deleted} 逻辑位，且审计日志要能指回操作人）。删掉账号，日志里的 {@code user_id}
 * 就成了悬空引用，审计断链——所以停用是唯一的「离开」方式。
 *
 * <p>对应 tasks 2.3.14。
 */
public enum UserStatus {

    ENABLED("启用"),
    DISABLED("停用");

    private final String code;

    UserStatus(String code) {
        this.code = code;
    }

    /** DB 存储值，与 {@code ck_user_70} 逐字一致。 */
    public String code() {
        return code;
    }

    /**
     * 按 DB 存储值反查（中文值与表上的 CHECK 约束逐字一致）。
     *
     * <p>与 {@link DataScope#of(String)} 同一约定：未知取值返回空，由调用方决定拒绝还是兜底。
     */
    public static Optional<UserStatus> of(String code) {
        if (code == null) {
            return Optional.empty();
        }
        for (UserStatus value : values()) {
            if (value.code.equals(code)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
