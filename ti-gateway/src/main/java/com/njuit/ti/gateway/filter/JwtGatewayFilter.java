package com.njuit.ti.gateway.filter;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.security.AuthHeaders;
import com.njuit.ti.common.security.JwtUtils;
import com.njuit.ti.common.security.PublicPaths;
import com.njuit.ti.common.trace.TraceContext;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 网关 JWT 校验与身份头注入（tasks 4.1.4，依据 plan 7.1、AC-40）。
 *
 * <p><b>这是全站唯一的安全边界。</b>服务内按 5.2.1 不再二次验签，只读 {@code X-User-*} 头——
 * 因此本类的任何一处疏漏都会直接变成越权，而不会在后面被拦住。
 *
 * <p><b>五个必须做对的地方。</b>
 * <ol>
 *   <li><b>先剥同名头，再注入。</b>客户端自带的 {@code X-User-Id / X-User-Roles /
 *       X-User-Data-Scope} 一律先删掉（含白名单路径）。不剥的话，
 *       {@code curl -H 'X-User-Roles: SYS_ADMIN'} 就是系统管理员——
 *       这种「看起来有鉴权」的状态比完全没有鉴权更危险。</li>
 *   <li><b>令牌原文不透传。</b>下游不需要它，多留一处就是多一处泄露面（日志、链路抓包）。</li>
 *   <li><b>验签失败一律 401，不区分原因</b>（防探测：过期 / 签名错 / 非访问令牌对外同形），
 *       具体原因只进日志。</li>
 *   <li><b>401 不带业务码。</b>plan 6.1 的六个码里没有「未认证」（40301 是「已认证但无权限」），
 *       前端 {@code request.ts} 也已按 HTTP 401 分流（清态 + 跳登录、不读 body）。
 *       自创一个码会让前端的码表与后端不一致，而这类不一致只会在线上某次登录过期时暴露。</li>
 *   <li><b>没有密钥就全拒（fail-closed）。</b>{@code ti.jwt.secret} 未配置时
 *       {@code ti-common} 不注册 {@code JwtUtils}（1.1.10 的「七服务可启动」要求）。
 *       此时若放行，等于网关根本不鉴权；若启动失败，又破坏已验收的启动基线。
 *       故取第三条路：白名单照常放行，其余一律 401，并在启动时 WARN 一次。</li>
 * </ol>
 *
 * <p><b>白名单恰好两条</b>（4.1.3 判据）：登录与健康检查。刻意用 {@code equals} 而非
 * {@code startsWith}——前缀匹配会把 {@code /api/v1/system/auth/login/../users} 一类路径、
 * 以及将来新增的 {@code /actuator/**} 端点一并放进来，白名单就成了隐式扩权。
 * 5.2.2 的服务侧白名单需与此一致；届时若两侧都要用，把常量下沉到 {@code ti-common}
 * （与 {@link AuthHeaders} 同理：同一事实只能有一份定义）。
 *
 * <p><b>顺序</b>取 {@link Ordered#HIGHEST_PRECEDENCE} + 1：traceId 必须先进来（否则 401
 * 那条响应没有 traceId 可报障），但不能与 traceId 过滤器同值——同值时两者的先后未定义。
 */
@Component
public class JwtGatewayFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(JwtGatewayFilter.class);

    /**
     * 登录：唯一不需要令牌的业务入口。
     *
     * <p><b>5.2.2 下沉</b>：常量改指向 {@link PublicPaths}，服务侧 {@code SecurityConfig}
     * 与网关共用同一份白名单（本类注释早已预留这一指向）。保留本类别名是为了不改动
     * 既有测试对 {@code JwtGatewayFilter.PUBLIC_PATHS} 的引用。
     */
    public static final String LOGIN_PATH = PublicPaths.LOGIN_PATH;

    /** 健康检查：见 {@link PublicPaths#HEALTH_PATH}。 */
    public static final String HEALTH_PATH = PublicPaths.HEALTH_PATH;

    /** 白名单（4.1.3 判据：恰好两条）。公开给测试与 5.2.2 对齐用。 */
    public static final List<String> PUBLIC_PATHS = PublicPaths.PUBLIC_PATHS;

    /**
     * 内部端点：网关**直接短路**，不转发下游（tasks 4.2.4 判据、plan 6.2 的 E-02 第 3 点）。
     *
     * <p>为什么不在路由表里处理：试过 {@code uri: no://op} + {@code SetStatus=403}，
     * 实测返回 503——Netty 转发到未识别 scheme 时抛错，{@code SetStatus} 来不及生效；
     * Spring Cloud Gateway 没有内置的中断型 filter，短路只能写在 {@code GlobalFilter} 里。
     *
     * <p>为什么短路而不是「验签后放行」：这两个端点对**任何用户**都不开放——
     * 放行等于给出绕过抽取流程直接改状态、或绕过导入校验直接推数据的入口。
     * 服务侧另有服务间令牌（{@code ServiceTokenGuard}）兜第二道，两道都要有：
     * 网关是边界，服务侧是最后一道，任一被误配都不至于直接失守。
     */
    public static final List<String> INTERNAL_PATHS = PublicPaths.INTERNAL_PATHS;

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String BEARER_SCHEME = "Bearer";

    /** 未配置密钥时为 {@code null}（见类注释第 ⑤ 条）。 */
    private final JwtUtils jwtUtils;

    public JwtGatewayFilter(ObjectProvider<JwtUtils> jwtUtilsProvider) {
        this.jwtUtils = jwtUtilsProvider.getIfAvailable();
        if (this.jwtUtils == null) {
            log.warn("未配置 ti.jwt.secret：网关无法验签，除白名单 {} 外的请求将一律 401（fail-closed）。"
                    + "若这是有意为之（例如只跑路由冒烟），请忽略本行；否则请注入 TI_JWT_SECRET。",
                    PUBLIC_PATHS);
        }
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest inbound = exchange.getRequest();
        String path = inbound.getURI().getPath();

        // 第一步永远是剥：白名单路径也剥，否则可借登录接口把伪造头送进 system 服务
        ServerHttpRequest stripped = inbound.mutate()
                .headers(headers -> {
                    headers.remove(AuthHeaders.USER_ID);
                    headers.remove(AuthHeaders.ROLES);
                    headers.remove(AuthHeaders.DATA_SCOPE);
                    headers.remove(HttpHeaders.AUTHORIZATION);
                })
                .build();

        if (PUBLIC_PATHS.contains(path)) {
            return chain.filter(exchange.mutate().request(stripped).build());
        }

        // 内部端点：连验签都不做，直接 403 并短路——不转发即「网关侧不路由该路径」
        if (INTERNAL_PATHS.contains(path)) {
            log.info("拒绝外部访问内部端点 path={} traceId={}", path,
                    exchange.getRequest().getHeaders().getFirst("X-Trace-Id"));
            exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
            return exchange.getResponse().setComplete();
        }

        if (jwtUtils == null) {
            return reject(exchange, path, "未配置 ti.jwt.secret，无法验签");
        }

        String authorization = inbound.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authorization == null) {
            return reject(exchange, path, "缺少 Authorization 头");
        }
        if (!authorization.startsWith(BEARER_PREFIX)) {
            // 裸令牌与 Basic 都归到这里：只认 RFC 6750 的 Bearer
            return reject(exchange, path, "Authorization 不是 Bearer 形态");
        }
        String token = authorization.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            return reject(exchange, path, "Bearer 后为空白");
        }

        Claims claims;
        try {
            claims = jwtUtils.parse(token);
        } catch (JwtException | IllegalArgumentException e) {
            // 过期 / 签名不符 / 格式非法同形对外；原因只进日志
            return reject(exchange, path, "令牌不可用：" + e.getMessage());
        }

        if (!jwtUtils.isAccessToken(claims)) {
            return reject(exchange, path, "非访问令牌（刷新令牌不能访问业务接口）");
        }

        String userId = claims.get(JwtUtils.CLAIM_USER_ID, String.class);
        if (userId == null || userId.isBlank()) {
            return reject(exchange, path, "令牌缺少用户标识");
        }

        // claim 存中文值（与 sys_role.data_scope 同源），头必须传 ASCII 枚举名：
        // HTTP 头按 ISO-8859-1 编码，中文会被 Netty 替换成 '?'（实测下游收到 "????+????"），
        // 服务侧反查失败后所有业务请求 40301。折算不了的说明签发端与枚举已不一致，拒绝。
        DataScope scope = DataScope.of(claims.get(JwtUtils.CLAIM_DATA_SCOPE, String.class)).orElse(null);
        if (scope == null) {
            return reject(exchange, path, "令牌含未知数据范围：" + claims.get(JwtUtils.CLAIM_DATA_SCOPE, String.class));
        }

        ServerHttpRequest authenticated = stripped.mutate()
                .headers(headers -> {
                    headers.set(AuthHeaders.USER_ID, userId);
                    headers.set(AuthHeaders.ROLES, rolesOf(claims));
                    headers.set(AuthHeaders.DATA_SCOPE, scope.name());
                })
                .build();

        return chain.filter(exchange.mutate().request(authenticated).build());
    }

    /**
     * 角色列表 → 逗号分隔。
     *
     * <p>空结果返回空串而不是省略该头：服务侧 {@code AuthContext.fromHeaders} 见到空值会
     * 40301 显式失败；若省略头，成因（签发端漏角色 / 网关漏注入）在日志上看起来一样。
     */
    private static String rolesOf(Claims claims) {
        Object raw = claims.get(JwtUtils.CLAIM_ROLES);
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return "";
        }
        return list.stream()
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .collect(Collectors.joining(","));
    }

    private Mono<Void> reject(ServerWebExchange exchange, String path, String reason) {
        log.warn("网关拒绝请求 path={} reason={} traceId={}", path, reason,
                exchange.getRequest().getHeaders().getFirst(TraceContext.HEADER));
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, BEARER_SCHEME);
        return exchange.getResponse().setComplete();
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 1;
    }
}
