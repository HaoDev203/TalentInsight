package com.njuit.ti.common.infra.llm;

import java.util.Objects;

/**
 * 模型调用的三态结果（tasks 5.5.1；BI-09、TR-03）。
 *
 * <p><b>「模型不可用」是独立于「抽到了 / 没有」的第三态</b>，不能靠空字符串或空 JSON 表达：
 * 前者会把故障伪装成「这条岗位没技能」，后者会让解析失败与「确实没有」共用一条降级路径。
 * 失败时标志为 {@code unavailable=true}、内容为空、原因非空，调用方据此走「先入库标未抽取、后补抽」。
 *
 * <p>类名沿用 5.5.1 判据中的 `ExtractResult`，但它承载所有模板的调用结果，不只 T-01 抽取。
 * 这里用 final 类而非 record：record 会生成实例方法 {@code unavailable()}，与判据要求保留的
 * 静态工厂 {@link #unavailable()} 同签名，Java 不允许两者共存。
 */
public final class ExtractResult {

    private final String content;
    private final boolean unavailable;
    private final String reason;

    private ExtractResult(String content, boolean unavailable, String reason) {
        if (unavailable) {
            if (reason == null || reason.isBlank()) {
                throw new IllegalArgumentException("不可用时必须给出原因（traceId 或故障类型）");
            }
        } else {
            Objects.requireNonNull(content, "成功时内容不能为 null（没有内容请写空对象 JSON）");
            if (reason != null) {
                throw new IllegalArgumentException("成功结果不携带失败原因");
            }
        }
        this.content = content;
        this.unavailable = unavailable;
        this.reason = reason;
    }

    public static ExtractResult ok(String content) {
        return new ExtractResult(Objects.requireNonNull(content, "内容不能为空"), false, null);
    }

    public static ExtractResult unavailable() {
        return unavailable("模型不可用");
    }

    public static ExtractResult unavailable(String reason) {
        return new ExtractResult(null, true, reason);
    }

    public String content() {
        return content;
    }

    public boolean isUnavailable() {
        return unavailable;
    }

    public String reason() {
        return reason;
    }
}
