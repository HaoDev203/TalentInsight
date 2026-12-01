package com.njuit.ti.common.enums;

/**
 * 操作日志结果（`db-design` §6.2.7 {@code sys_op_log.result}，约束 {@code ck_oplog_result}）。
 *
 * <p>两值与 {@code ck_oplog_result} 逐字同值。<b>失败也要记</b>：只记成功行的日志会把
 * 「连续 20 次登录失败」这种最需要告警的信号滤掉（NFR-10）。
 *
 * <p>与 {@link RowResult} 字面同为「成功/失败」但<b>不复用</b>：一个是导入逐行受理结果，
 * 一个是操作审计结果，共用枚举会让将来「部分成功」这类扩展互相牵扯。
 *
 * <p>对应 tasks 2.3.16。
 */
public enum LogResult {

    SUCCESS("成功"),
    FAILURE("失败");

    private final String code;

    LogResult(String code) {
        this.code = code;
    }

    /** DB 存储值，与 {@code ck_oplog_result} 逐字一致。 */
    public String code() {
        return code;
    }
}
