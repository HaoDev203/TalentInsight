package com.njuit.ti.common.security;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import io.jsonwebtoken.Claims;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 当前用户与数据范围（plan 2.6、7.1、7.3；BI-08 的运行时载体）。
 *
 * <p><b>为什么必须有这个类型</b>：数据范围若靠前端传参，改一个参数就绕过（BI-08）。plan 7.1 要求
 * 「数据范围只从 {@code AuthContext} 取」，故它由访问令牌的 Claims 解析而来，服务内只读、不落库、
 * 也不从请求体读任何范围字段。
 *
 * <p>三条纪律：
 * <ol>
 *   <li>**范围以令牌的 {@code dataScope} 为准**：它是登录时按角色折算出的**单值**，
 *       本类不重新推算「角色 → 范围」。若在这里再算一遍，登录侧与这里就成了两处口径，
 *       改一处必然漏另一处（BI-11 的同款教训）；</li>
 *   <li>**刷新令牌不能当访问令牌**：它只带 {@code userId}，角色与范围为空——解析即拒，
 *       不降级成「匿名用户」，否则最危险的静默降级就发生在登录链路上；</li>
 *   <li>**未知角色码、未知数据范围一律拒绝**：丢一个角色会把「本该拒的」变成「放行」，
 *       丢一个范围会让字段级过滤整块失效，且两者都不会报错、只会安静地多看或少看数据。</li>
 * </ol>
 *
 * <p>错误码取 {@link ErrorCode#NO_PERMISSION}（40301）：本系统只定义六个错误码（plan 6.1），
 * 其中没有 401；令牌结构不合法既不能当 400（参数错）也不能当 500（系统故障），
 * 按「权限不足拒绝」落 403 是六码内唯一不误导值守判断的选择（登记于 tasks §0.1 P-31）。
 *
 * <p>对应 tasks 2.4.19 的前置补件（P-16）。
 *
 * @param userId    当前用户标识
 * @param roles     角色码集合，不可为空、不可变
 * @param dataScope 数据范围（单值，来自令牌）
 */
public record AuthContext(long userId, Set<RoleCode> roles, DataScope dataScope) {

    public AuthContext {
        if (userId <= 0) {
            throw new IllegalArgumentException("当前用户标识必须为正数，实际为 " + userId);
        }
        if (roles == null || roles.isEmpty()) {
            throw new IllegalArgumentException("当前用户至少需要一个角色");
        }
        if (dataScope == null) {
            throw new IllegalArgumentException("数据范围不能为空");
        }
        roles = Set.copyOf(new LinkedHashSet<>(roles));
    }

    /**
     * 由访问令牌的 Claims 解析。
     *
     * @throws IllegalArgumentException Claims 本身为 null（编程错误）
     * @throws BusinessException        {@code NO_PERMISSION}：缺用户标识/角色/数据范围，或取值不可识别
     */
    public static AuthContext fromClaims(Claims claims) {
        if (claims == null) {
            throw new IllegalArgumentException("Claims 不能为空");
        }
        return new AuthContext(
                parseUserId(claims.get(JwtUtils.CLAIM_USER_ID, String.class)),
                parseRoles(claims.get(JwtUtils.CLAIM_ROLES)),
                parseDataScope(claims.get(JwtUtils.CLAIM_DATA_SCOPE, String.class)));
    }

    /**
     * 由网关注入的身份头解析（{@link AuthHeaders}；tasks 4.1.1、4.1.3、5.2.1）。
     *
     * <p><b>为什么服务侧从这里取而不是再解析令牌</b>：5.2.1 的判据明写「服务内不重复验签」——
     * 验签是网关的职责（4.1.3），服务侧只做映射。若在这里再解析一次 Authorization，
     * 就会出现两套「谁算合法令牌」的口径，而网关放行、服务拒绝（或反之）时最难排查。
     *
     * <p>三项任一缺失或不可识别都抛 {@code NO_PERMISSION}，<b>不降级为匿名</b>——
     * 匿名上下文会让「本该拒绝」的请求走进业务逻辑，且不会有任何日志提示。
     *
     * @param userId        {@link AuthHeaders#USER_ID} 的原始值，可为 null（未注入）
     * @param rolesCsv      {@link AuthHeaders#ROLES} 的原始值，逗号分隔，可为 null
     * @param dataScopeCode {@link AuthHeaders#DATA_SCOPE} 的原始值，可为 null
     */
    public static AuthContext fromHeaders(String userId, String rolesCsv, String dataScopeCode) {
        // 消息按来源分治：头缺失最常见的成因是网关白名单/路由配错，不是签名不对。
        // 若这里沿用「令牌缺少…」的文案，运维会去查 JwtUtils，而问题在网关配置。
        if (userId == null || userId.isBlank()) {
            throw new BusinessException(ErrorCode.NO_PERMISSION,
                    "缺少用户标识（网关未注入 " + AuthHeaders.USER_ID + " 头）");
        }
        if (dataScopeCode == null || dataScopeCode.isBlank()) {
            throw new BusinessException(ErrorCode.NO_PERMISSION,
                    "缺少数据范围（网关未注入 " + AuthHeaders.DATA_SCOPE + " 头）");
        }
        return new AuthContext(parseUserId(userId), parseRolesCsv(rolesCsv), parseDataScopeName(dataScopeCode));
    }

    public boolean hasRole(RoleCode role) {
        return role != null && roles.contains(role);
    }

    /**
     * 是否超级管理员（{@code SYS_ADMIN}，spec D-37 / plan 7.1、7.2）。
     *
     * <p><b>只回答"是谁"，不回答"能看什么"</b>：超管豁免只发生在功能权限这一层
     * （见 {@link #requireAnyRole}）；数据范围与字段脱敏分别由令牌 {@code dataScope}
     * 与 {@code FieldMaskAdvice} 决定，**都不经过本方法**。把三者混在一起判，等于
     * 把"管理员"从一个角色变成一个不可审计的开关。
     */
    public boolean isSuperAdmin() {
        return roles.contains(RoleCode.SYS_ADMIN);
    }

    /**
     * 角色闸门：当前上下文不含其中任一角色即 {@code 40301}（tasks 4.2~4.7 的「非 X 角色 → 40301」判据）。
     *
     * <p><b>为什么用角色而不是权限点</b>：权限点→角色的矩阵（spec 4.4 的 21×6）
     * 落在 {@code ti-system} 的 {@code FunctionPermissionMatrix}，其余五个业务服务依赖不到它
     * （plan 2.6 S-02 禁止业务模块互相引用）。Phase 4 的判据本身写的也是角色
     * （「五种非审计员角色逐一断言」「负责人/教师/数据分析员三种角色」），
     * 故这一层按角色判定；权限点级拦截随 5.2 的 {@code SecurityConfig} + {@code @PreAuthorize}
     * 统一接管，届时本方法只换实现、判据不变。
     *
     * <p><b>为什么闸门放在 {@code AuthContext} 而不是各 Controller</b>：越权是安全边界，
     * 不允许出现「这个服务写对了、那个服务漏了」。写成类型上的方法，漏用会在评审 diff 里显形；
     * 若各服务各写一个 {@code if (!roles.contains(...)) throw ...}，漏用只是少几行、看不出来。
     *
     * <p><b>超管短路（spec v2.5 / D-37，2026-12-02 人类裁决）</b>：{@code SYS_ADMIN} 在遍历
     * {@code allowed} 之前直接放行。选在这里而不是逐处往白名单里加枚举，理由是**漏不了**——
     * 全仓 20 处闸门散在 6 个服务，逐处补必然漏，且新写的接口默认不含 {@code SYS_ADMIN}，
     * 缺陷会以「超管又没有权限了」的同一形态反复出现；短路是一处改动、全局生效、语义只有一条。
     * 代价写在文档里：这使 spec 4.4 第 4 条「系统管理员不参与业务数据」的**实现约束**失效
     * （职责分工的表述仍保留），审计独立性改由库层兜（{@code sys_op_log} 对 {@code ti_system}
     * 无 UPDATE / DELETE）。**不要**在这个方法里再加数据范围判断——那会让超管同时绕过 BI-08。
     *
     * @param allowed 允许通过的角色（至少一个）
     * @throws IllegalArgumentException 未给出任何允许角色（编程错误：闸门等于没设）
     * @throws BusinessException        {@code NO_PERMISSION}：当前角色不在允许集合内
     */
    public void requireAnyRole(RoleCode... allowed) {
        if (allowed == null || allowed.length == 0) {
            throw new IllegalArgumentException("角色闸门必须至少给出一个允许角色");
        }
        if (isSuperAdmin()) {
            return;
        }
        for (RoleCode role : allowed) {
            if (roles.contains(role)) {
                return;
            }
        }
        throw new BusinessException(ErrorCode.NO_PERMISSION,
                "当前角色无权执行该操作，需要其中之一：%s", java.util.Arrays.toString(allowed));
    }

    private static long parseUserId(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "令牌缺少用户标识");
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            // userId 里的数字在跨语言解析时有类型歧义，签发端统一写字符串；这里解析不了就是令牌被改过
            throw new BusinessException(ErrorCode.NO_PERMISSION, "令牌用户标识非法：" + raw);
        }
    }

    private static Set<RoleCode> parseRoles(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new BusinessException(ErrorCode.NO_PERMISSION,
                    "令牌缺少角色（刷新令牌不能用于访问业务接口）");
        }
        return toRoleCodes(list);
    }

    /** 头里的角色是逗号分隔串（HTTP 头放不了数组），拆开后与 claim 走同一套校验。 */
    private static Set<RoleCode> parseRolesCsv(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "缺少用户角色（网关未注入身份头）");
        }
        List<String> codes = Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(code -> !code.isEmpty())
                .toList();
        if (codes.isEmpty()) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "缺少用户角色（网关未注入身份头）");
        }
        return toRoleCodes(codes);
    }

    private static Set<RoleCode> toRoleCodes(List<?> list) {
        Set<RoleCode> roles = new LinkedHashSet<>();
        for (Object item : list) {
            if (!(item instanceof String code) || code.isBlank()) {
                throw new BusinessException(ErrorCode.NO_PERMISSION, "令牌角色格式不合法：" + item);
            }
            try {
                roles.add(RoleCode.valueOf(code));
            } catch (IllegalArgumentException e) {
                throw new BusinessException(ErrorCode.NO_PERMISSION, "令牌含未知角色：" + code);
            }
        }
        return roles;
    }

    private static DataScope parseDataScope(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException(ErrorCode.NO_PERMISSION,
                    "令牌缺少数据范围（刷新令牌不能用于访问业务接口）");
        }
        return DataScope.of(raw)
                .orElseThrow(() -> new BusinessException(ErrorCode.NO_PERMISSION,
                        "令牌含未知数据范围：" + raw));
    }

    /**
     * 头里的数据范围按**枚举名**解析（{@code ALL} / {@code CAMPUS_DETAIL_OUTSIDE_AGGREGATE} …），
     * 与 claim 的解析分开，因为两者承载的取值形态不同。
     *
     * <p><b>为什么不沿用头里传中文值（实测踩过，2026-12-01）</b>：HTTP 头按 ISO-8859-1 编码，
     * Netty 写头时把无法表示的字符替换成 {@code '?'}——真实链路抓包为
     * {@code X-User-Data-Scope: ????+????}（hex {@code 3f3f3f3f2b3f3f3f3f}）。
     * 于是 {@code DataScope.of("????+????")} 反查为空，除「全部 / 日志只读」以外的角色
     * 过网关后访问任何业务接口都被拒成 40301。单测发现不了：{@code MockServerWebExchange}
     * 不经过 Netty 的头编码，中文原样保留，用例全绿。
     *
     * <p>令牌 claim 仍存中文值（{@code sys_role.data_scope} 同值，便于对账），只在网关转头时
     * 折算成枚举名——ASCII 头不依赖任何字符集约定，跨语言、跨代理都稳。
     */
    private static DataScope parseDataScopeName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException(ErrorCode.NO_PERMISSION,
                    "缺少数据范围（网关未注入 " + AuthHeaders.DATA_SCOPE + " 头）");
        }
        try {
            return DataScope.valueOf(raw.trim());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.NO_PERMISSION,
                    "身份头含未知数据范围：" + raw + "（应为枚举名，不是中文值）");
        }
    }
}
