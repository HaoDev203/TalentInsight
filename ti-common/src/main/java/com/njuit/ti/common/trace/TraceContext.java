package com.njuit.ti.common.trace;

import org.slf4j.MDC;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 一次请求的追踪标识（plan 3.3 R4、8.2）。
 *
 * <p>放在 {@code trace} 包而不是 {@code TraceIdFilter} 内部：入站写入（Filter）与出站回带
 * （{@code ApiResponse} 的 {@code traceId} 字段）必须用同一组键，否则两边各写一份必然漂移。
 *
 * <p>键名与请求头名在此唯一定义，其他类只引用常量，不重复字面量。
 */
public final class TraceContext {

    /** 入站请求头与出站响应头共用的名字。 */
    public static final String HEADER = "X-Trace-Id";

    /** MDC 键名，日志模板（logback 的 {@code %X{traceId}}）依赖此值。 */
    public static final String MDC_KEY = "traceId";

    /**
     * 可接受的 traceId 形态：只允许字母、数字、连字符与下划线，长度 8~64。
     *
     * <p>不校验的后果不只是脏数据——调用方可以把换行符塞进该头，直接伪造日志行（日志注入）。
     * 所以非法值一律丢弃并重新生成，而不是原样透传。
     */
    private static final Pattern ACCEPTABLE = Pattern.compile("^[A-Za-z0-9_-]{8,64}$");

    private TraceContext() {
    }

    /** 当前线程的 traceId，未设置时返回 {@code null}。 */
    public static String current() {
        return MDC.get(MDC_KEY);
    }

    /**
     * 取当前 traceId，没有就生成一个并写入 MDC。
     *
     * <p>写入 MDC 而不是只返回：同一请求内多处取 traceId 必须一致，
     * 否则响应体里的值与日志里的值会对不上，排查时等于没有。
     */
    public static String getOrCreate() {
        String existing = current();
        if (existing != null && !existing.isBlank()) {
            return existing;
        }
        String created = newTraceId();
        MDC.put(MDC_KEY, created);
        return created;
    }

    /** 判断外部传入的 traceId 是否可接受（长度与字符集都合规）。 */
    public static boolean isAcceptable(String candidate) {
        return candidate != null && ACCEPTABLE.matcher(candidate).matches();
    }

    public static String newTraceId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    public static void put(String traceId) {
        MDC.put(MDC_KEY, traceId);
    }

    public static void clear() {
        MDC.remove(MDC_KEY);
    }
}
