package com.njuit.ti.common.security;

/**
 * 当前请求 {@link AuthContext} 的载体（tasks 5.2.1 / 5.2.4 / 5.2.5）。
 *
 * <p>服务侧闸门解析网关注入的身份头后放入；{@code FieldMaskAdvice} 与 MyBatis 的
 * {@code DataScopeInterceptor} 从此处取数据范围——它们拿不到 {@code HttpServletRequest}，
 * plan 7.3 又要求「范围只从 AuthContext 取、不接受请求参数」，故需要这么一个传递通道。
 *
 * <p><b>必须在 {@code afterCompletion} 清理</b>：Servlet 容器线程复用，残留的上下文会把
 * 上一个用户的数据范围带给下一个请求，且不会有任何异常提示。
 */
public final class AuthContextHolder {

    private static final ThreadLocal<AuthContext> CURRENT = new ThreadLocal<>();

    private AuthContextHolder() {
    }

    public static void set(AuthContext context) {
        CURRENT.set(context);
    }

    /** 未装配闸门（如 test profile 直连 MockMvc）时返回 {@code null}，调用方按「不施加限制」处理。 */
    public static AuthContext get() {
        return CURRENT.get();
    }

    public static void clear() {
        CURRENT.remove();
    }
}
