package com.njuit.ti.common.exception;

import com.njuit.ti.common.web.ErrorCode;

import java.util.Objects;

/**
 * 可预期的业务失败（plan 6.1、8.3）。
 *
 * <p>只表达「业务规则不允许」，不表达「系统坏了」——后者用运行时异常兜底成 {@code 50000}。
 * 分界线见 plan 8.3：调用方必须处理的可预期结果用返回值/业务码，不该发生的故障才抛异常；
 * 而这里抛异常是因为要一次性中断当前用例，不是为了用异常做分支（{@code if} 能判断的事不抛）。
 *
 * <p>{@code ErrorCode} 不可为 null：没有码的失败，调用方无法分支，等于把问题推给前端。
 */
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    public BusinessException(ErrorCode errorCode) {
        // 显式转型：避免 null 同时匹配 String 与 Object... 造成的可读性歧义
        this(errorCode, (String) null);
    }

    /**
     * @param message 面向使用者的说明，可用 {@code %s} 占位；{@code null} 时取错误码默认文案
     * @param args    插值参数。为空时不做 {@code String.format}，避免文案里的 {@code %} 被误解析
     */
    public BusinessException(ErrorCode errorCode, String message, Object... args) {
        super(resolveMessage(errorCode, message, args));
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    /**
     * 在 {@code super(...)} 的参数位置完成校验，是 {@code this.errorCode = errorCode} 非空的前提。
     *
     * <p>写成静态方法而不是构造器里的 {@code requireNonNull}：{@code super()} 必须是第一句，
     * 无法先校验再调父构造器；若在父构造器之后才校验，异常已经带着 {@code null} 码构造出来了。
     */
    private static String resolveMessage(ErrorCode errorCode, String message, Object[] args) {
        ErrorCode code = Objects.requireNonNull(errorCode, "ErrorCode 不能为 null：业务失败必须携带错误码");
        if (message == null) {
            return code.defaultMessage();
        }
        if (args == null || args.length == 0) {
            return message;
        }
        return String.format(message, args);
    }
}
