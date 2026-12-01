package com.njuit.ti.common.security;

/**
 * 服务间调用标识头（tasks 4.2.3/4.2.4 的内部端点前置；plan 6.2 的 E-02「鉴权走服务间令牌」）。
 *
 * <p><b>为什么需要它与 {@link AuthHeaders} 区分开</b>：用户身份头回答「谁在调用」，
 * 令牌回答「是不是我们自己人」。内部端点（抽取状态回写、接口接入）对**任何用户**都不开放——
 * 开放即等于给出绕过抽取流程直接改状态的入口（plan 6.2 的四点设计之第 3 点）。
 * 因此这两类端点必须校验「服务间令牌」，而不是「角色」。
 *
 * <p><b>为什么不复用 JWT</b>：访问令牌由网关签发、代表某个用户，它天然会被下发给浏览器；
 * 服务间调用的凭据不能出现在浏览器可及的任何位置。两者混用一个通道，
 * 就等于把内部凭据的泄露面扩大到前端。
 *
 * <p><b>配置项 {@code ti.internal.token} 缺省为空即拒</b>：没配就等于没开这个能力，
 * 而不是「不校验」。空值放行会让「忘了配」表现成「一切正常」，而这正是最危险的一种漏配。
 *
 * <p>待 5.2 的 {@code SecurityConfig} 统一接管（届时改为服务间过滤器 + 令牌轮换），
 * 本常量与校验点的判据不变。对应 tasks §0.1 P-58。
 */
public final class InternalHeaders {

    /** 服务间令牌；值来自配置 {@code ti.internal.token}，按 ISO-8859-1 安全的 ASCII 串下发。 */
    public static final String SERVICE_TOKEN = "X-Service-Token";

    /** 令牌的配置键。 */
    public static final String SERVICE_TOKEN_PROPERTY = "ti.internal.token";

    private InternalHeaders() {
    }
}
