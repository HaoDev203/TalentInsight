package com.njuit.ti.common.web;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.trace.TraceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 全局异常映射（tasks 1.2.5、plan 6.1／8.3）。
 *
 * <p>三条纪律：
 * <ol>
 *   <li><b>HTTP 状态与业务码同时正确</b>——业务失败用 4xx/5xx，不用 200 包失败（plan 6.1「禁止」栏）；</li>
 *   <li><b>不泄露内部细节</b>——未知异常只回固定文案 + {@code traceId}，堆栈只进日志；</li>
 *   <li><b>不吞异常</b>——所有分支都有日志，{@code 50000} 分支必须带堆栈，否则线上等于蒙眼排障。</li>
 * </ol>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** 逐字段的校验失败项，挂在 {@code data} 上供前端定位到输入框。 */
    public record FieldViolation(String field, String message) {
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> onBusiness(BusinessException ex) {
        ErrorCode code = ex.getErrorCode();
        log.info("业务失败 code={} traceId={} message={}", code.code(), TraceContext.current(), ex.getMessage());
        return ResponseEntity.status(code.httpStatus())
                .body(ApiResponse.fail(code, ex.getMessage()));
    }

    /**
     * {@code @Valid} 校验失败。
     *
     * <p>字段名既进 {@code message}（便于人直接读日志/提示）也进 {@code data[]}（便于前端定位），
     * 不是冗余：前者给监控与技术支持，后者给表单组件。
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<List<FieldViolation>>> onValidation(MethodArgumentNotValidException ex) {
        List<FieldViolation> violations = ex.getBindingResult().getFieldErrors().stream()
                .map(this::toViolation)
                .toList();
        String fields = violations.stream()
                .map(FieldViolation::field)
                .distinct()
                .collect(Collectors.joining(", "));
        String message = fields.isEmpty() ? "参数校验失败" : "参数校验失败: " + fields;
        log.info("参数校验失败 traceId={} fields={}", TraceContext.current(), fields);
        return ResponseEntity.status(ErrorCode.PARAM_INVALID.httpStatus())
                .body(ApiResponse.fail(ErrorCode.PARAM_INVALID, message, violations));
    }

    /**
     * 兜底。
     *
     * <p>先拦一道 Spring MVC 自身的 4xx（未匹配路径、方法不支持）：这些是「调用方请求不对」，
     * 若一并归成 {@code 50000}，监控上会把用户输错地址表现成服务故障，误导值班判断。
     * 只有真正的 5xx 与未知异常才记为错误。
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> onUnknown(Exception ex) {
        if (ex instanceof ErrorResponse errorResponse && errorResponse.getStatusCode().is4xxClientError()) {
            ErrorCode code = errorResponse.getStatusCode().value() == HttpStatus.NOT_FOUND.value()
                    ? ErrorCode.NOT_FOUND
                    : ErrorCode.PARAM_INVALID;
            log.info("请求不合法 status={} traceId={} type={}",
                    errorResponse.getStatusCode().value(), TraceContext.current(), ex.getClass().getSimpleName());
            return ResponseEntity.status(errorResponse.getStatusCode())
                    .body(ApiResponse.fail(code, code.defaultMessage()));
        }
        log.error("未处理异常 traceId={} type={}", TraceContext.current(), ex.getClass().getName(), ex);
        return ResponseEntity.status(ErrorCode.SYSTEM_ERROR.httpStatus())
                .body(ApiResponse.fail(ErrorCode.SYSTEM_ERROR));
    }

    private FieldViolation toViolation(FieldError fieldError) {
        String reason = fieldError.getDefaultMessage() == null ? "不合法" : fieldError.getDefaultMessage();
        return new FieldViolation(fieldError.getField(), reason);
    }
}
