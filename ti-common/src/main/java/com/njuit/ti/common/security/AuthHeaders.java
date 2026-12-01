package com.njuit.ti.common.security;

/**
 * 网关注入的用户身份头（tasks 4.1.3 注入、5.2.1 消费；plan 7.1）。
 *
 * <p><b>为什么要有这个常量类</b>：头名同时出现在网关（写入）与六个业务服务（读取）两侧，
 * 任何一处拼错都不会报错——读到 {@code null} 只会表现为「没有角色」或「没有数据范围」，
 * 而这两者在鉴权上的后果都是静默放行或静默全拒。头名只能有一份定义。
 *
 * <p><b>三个头与令牌三个业务 claim 一一对应</b>（{@link JwtUtils#CLAIM_USER_ID}、
 * {@code CLAIM_ROLES}、{@code CLAIM_DATA_SCOPE}）：网关验签后把它们转成头，服务侧不再第二次
 * 解析令牌（5.2.1 判据「服务内不重复验签」）。
 * <ul>
 *   <li>{@code X-User-Id}：十进制数字的字符串，与 claim 的字符串存法一致；</li>
 *   <li>{@code X-User-Roles}：英文角色码，逗号分隔（HTTP 头不能放 JSON 数组），
 *       解析走 {@link com.njuit.ti.common.enums.RoleCode#valueOf}，未知码一律拒绝；</li>
 *   <li>{@code X-User-Data-Scope}：<b>枚举名</b>（如 {@code CAMPUS_DETAIL_OUTSIDE_AGGREGATE}），
 *       <b>不是</b> {@code sys_role.data_scope} 的中文值。</li>
 * </ul>
 *
 * <p><b>为什么数据范围传枚举名而不是中文值（2026-12-01 真实链路实测）</b>：HTTP 头按
 * ISO-8859-1 编码，Netty 写头时把中文替换成 {@code '?'}——下游抓到的是
 * {@code ????+????}，反查必然失败，除「全部 / 日志只读」外所有角色过网关即 40301。
 * 令牌 claim 保留中文（与库值同源、便于对账），只在网关转头时折算成 ASCII 枚举名。
 * 单测用 {@code MockServerWebExchange} 不走 Netty 编码，测不出这个问题，只能靠真实链路抓包。
 *
 * <p><b>头不可信</b>：网关必须剥掉客户端自带的同名头再注入（4.1.3），否则任何人手写
 * {@code X-User-Roles: SYS_ADMIN} 就能自封管理员。本类只负责名字与解析，信任边界在网关。
 *
 * <p>对应 tasks 4.1.1 的前置补件（P-55）。
 */
public final class AuthHeaders {

    /** 当前用户标识（{@code sys_user.id}）。 */
    public static final String USER_ID = "X-User-Id";

    /** 角色码，逗号分隔，如 {@code TEACHER,MAJOR_LEADER}。 */
    public static final String ROLES = "X-User-Roles";

    /** 数据范围，单个中文值（登录时按角色折算，见 {@code AuthService}）。 */
    public static final String DATA_SCOPE = "X-User-Data-Scope";

    private AuthHeaders() {
    }
}
