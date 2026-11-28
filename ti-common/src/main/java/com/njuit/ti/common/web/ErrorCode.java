package com.njuit.ti.common.web;

import org.springframework.http.HttpStatus;

/**
 * 统一错误码（plan 6.1、8.3）。
 *
 * <p><b>只有这六个。</b>新增码必须先改 plan 6.1 的错误码约定，再改这里——否则前端按码做的分支
 * 会在某个版本后静默走到 default，表现成「什么都没发生」。
 *
 * <p>码是给程序分支用的，HTTP 状态是给缓存、网关、监控用的，两者都要对：
 * 失败一律用 4xx/5xx，<b>不用 HTTP 200 包业务失败</b>（plan 6.1「禁止」栏）。
 */
public enum ErrorCode {

    /** 成功。唯一的 2xx 码。 */
    SUCCESS(0, HttpStatus.OK, "ok"),

    /** 参数/格式不合法：必填缺失、模板结构错、分页越界。 */
    PARAM_INVALID(40001, HttpStatus.BAD_REQUEST, "参数不合法"),

    /** 权限不足：功能权限点、数据范围、字段权限任一不满足。 */
    NO_PERMISSION(40301, HttpStatus.FORBIDDEN, "无权限"),

    /** 目标不存在，或不在当前用户可见范围内（后者也用 404，避免探测资源是否存在）。 */
    NOT_FOUND(40401, HttpStatus.NOT_FOUND, "数据不存在"),

    /** 可预期的业务状态冲突：重复导入、已归一、审批已处理。 */
    STATE_CONFLICT(40901, HttpStatus.CONFLICT, "状态冲突"),

    /** 系统故障与数据不一致。对外的消息固定，细节只进日志与 traceId。 */
    SYSTEM_ERROR(50000, HttpStatus.INTERNAL_SERVER_ERROR, "系统错误");

    private final int code;
    private final HttpStatus httpStatus;
    private final String defaultMessage;

    ErrorCode(int code, HttpStatus httpStatus, String defaultMessage) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    public int code() {
        return code;
    }

    public HttpStatus httpStatus() {
        return httpStatus;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
