package com.njuit.ti.common.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.njuit.ti.common.trace.TraceContext;

/**
 * 统一响应体（plan 6.1）：{@code code / message / data / traceId} 四字段恒定。
 *
 * <p>「恒定」是字面意思：{@code data} 为 {@code null} 时也要出现在 JSON 里。
 * 这是 {@code @JsonInclude(ALWAYS)} 的存在理由——全局 {@code JacksonConfig} 也做了同样设置，
 * 但响应体是对外契约，不能因为某个服务漏装配全局配置就少一个字段。
 *
 * <p>四条禁令（plan 6.1）：不返回裸数组；不在 {@code data} 里混入 {@code code}；
 * 不用 HTTP 200 包业务失败；不把异常堆栈塞进 {@code message}。
 *
 * @param <T> {@code data} 的类型；无数据时为 {@link Void}
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ApiResponse<T>(int code, String message, T data, String traceId) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(ErrorCode.SUCCESS.code(), ErrorCode.SUCCESS.defaultMessage(),
                data, TraceContext.getOrCreate());
    }

    public static ApiResponse<Void> ok() {
        return new ApiResponse<>(ErrorCode.SUCCESS.code(), ErrorCode.SUCCESS.defaultMessage(),
                null, TraceContext.getOrCreate());
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode) {
        return fail(errorCode, errorCode == null ? null : errorCode.defaultMessage(), null);
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode, String message) {
        return fail(errorCode, message, null);
    }

    /**
     * 失败响应。
     *
     * @param message 面向使用者的说明；{@code null} 时退回错误码的默认文案，绝不返回空串
     * @param data    附加信息（如逐字段校验错误）；正常为 {@code null}
     */
    public static <T> ApiResponse<T> fail(ErrorCode errorCode, String message, T data) {
        if (errorCode == null) {
            // 失败却没有码 = 调用方分支无依据，属于编码错误，必须当场炸而不是给个 0 蒙混过去
            throw new IllegalArgumentException("失败响应必须携带 ErrorCode");
        }
        if (errorCode == ErrorCode.SUCCESS) {
            throw new IllegalArgumentException("成功语义不得用 fail() 构造，请用 ok()");
        }
        String text = (message == null || message.isBlank()) ? errorCode.defaultMessage() : message;
        return new ApiResponse<>(errorCode.code(), text, data, TraceContext.getOrCreate());
    }
}
