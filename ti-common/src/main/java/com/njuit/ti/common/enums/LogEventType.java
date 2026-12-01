package com.njuit.ti.common.enums;

import java.util.Optional;

/**
 * 操作日志事件类型（`db-design` §6.2.7 {@code sys_op_log.event_type}，约束 {@code ck_oplog_81}）。
 *
 * <p>三值对应原 {@code sys_login_log} 并入后的三类行（DB-CUT-06）：
 * 登录、登出、业务操作。合并的理由是「审计要按时间线看一次会话」——分两张表就得先对齐时钟再归并。
 *
 * <p>与 {@code biz_type} 的联动：登录/登出行的 {@code biz_type} 为 NULL（无业务对象），
 * 业务操作行才可能有 {@code biz_type}。这条约束在 {@code SysOpLog} 构造期校验，
 * 本枚举只标出「哪些是登录类事件」。
 *
 * <p>对应 tasks 2.3.16。
 */
public enum LogEventType {

    LOGIN("登录"),
    LOGOUT("登出"),
    BIZ_OPERATION("业务操作");

    private final String code;

    LogEventType(String code) {
        this.code = code;
    }

    /** DB 存储值，与 {@code ck_oplog_81} 逐字一致。 */
    public String code() {
        return code;
    }

    /** 是否登录类事件（此类事件无业务对象，{@code biz_type} 必须为空）。 */
    public boolean isAuthenticationEvent() {
        return this == LOGIN || this == LOGOUT;
    }

    /**
     * 按 DB 存储值反查（中文值与表上的 CHECK 约束逐字一致）。
     *
     * <p>与 {@link DataScope#of(String)} 同一约定：未知取值返回空，由调用方决定拒绝还是兜底。
     */
    public static Optional<LogEventType> of(String code) {
        if (code == null) {
            return Optional.empty();
        }
        for (LogEventType value : values()) {
            if (value.code.equals(code)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
