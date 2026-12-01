package com.njuit.ti.common.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * 把网关注入的身份头解析成 {@link AuthContext} 方法参数（tasks 4.2~4.7 的鉴权前置）。
 *
 * <p><b>为什么需要它</b>：Phase 4 有 30 多个端点要「当前用户 / 当前角色 / 数据范围」。
 * 若每个方法都写三个 {@code @RequestHeader} 再手工拼 {@code AuthContext}，
 * 六个服务会各写一遍，且总有几处会漏掉 {@code fromHeaders} 而用 {@code null} 当匿名放行。
 * 解析器把这层收成一处，Controller 签名里出现 {@code AuthContext} 就等于「本接口必须带身份」。
 *
 * <p><b>为什么不放在各服务的 {@code config} 包</b>：它是契约层的公共件，与
 * {@code GlobalExceptionHandler} 同级；放进单个服务，其余五个服务就得复制。
 *
 * <p><b>为什么不在这里做权限判断</b>：本类只回答「你是谁」，不回答「你能不能」。
 * 角色闸门在 {@link AuthContext#requireAnyRole}（调用点可见、可测试），
 * 权限点与 {@code @PreAuthorize} 归 5.2 的 {@code SecurityConfig}——把两件事混在一个
 * 解析器里，越权排查时看不出究竟哪一层拒的。
 *
 * <p><b>缺头一律 40301，不降级为匿名</b>：见 {@link AuthContext#fromHeaders}——
 * 匿名上下文会让「本该拒绝」的请求走进业务逻辑，且不留任何日志痕迹。
 *
 * <p>对应 tasks 4.2.1 的前置补件（P-57）。
 */
public final class AuthContextArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return AuthContext.class.equals(parameter.getParameterType());
    }

    /**
     * @throws com.njuit.ti.common.exception.BusinessException {@code NO_PERMISSION}：
     *         三个身份头任一缺失或取值不可识别
     */
    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
        if (request == null) {
            // 编程错误：本解析器只在 Servlet 栈注册（TiCommonAutoConfiguration 的 ServletSection）
            throw new IllegalStateException("当前请求不是 Servlet 请求，无法解析 AuthContext");
        }
        return AuthContext.fromHeaders(
                request.getHeader(AuthHeaders.USER_ID),
                request.getHeader(AuthHeaders.ROLES),
                request.getHeader(AuthHeaders.DATA_SCOPE));
    }
}
