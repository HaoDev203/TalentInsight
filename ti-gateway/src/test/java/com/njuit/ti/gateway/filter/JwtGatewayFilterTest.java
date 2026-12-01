package com.njuit.ti.gateway.filter;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.security.AuthHeaders;
import com.njuit.ti.common.security.JwtProperties;
import com.njuit.ti.common.security.JwtUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 4.1.3 网关 JWT 校验（依据 plan 7.1、AC-40）。
 *
 * <p><b>为什么这一层必须有测试</b>：网关是**唯一**决定「请求能不能进业务服务」的地方。
 * 它错一次，后面的 21×6 权限矩阵、数据范围拦截全部失去意义——因为攻击者根本不用绕权限，
 * 直接伪造请求头进服务即可。所以本类不只验「有效令牌能过」，更要验三条拒绝路径：
 * 无令牌、令牌不可用、以及<b>客户端自带的身份头必须先被剥掉</b>。
 *
 * <p><b>「先剥同名头」是本类的核心用例</b>（P-55 ⑤）：{@code X-User-*} 是网关注入的信任凭据，
 * 服务侧据此判身份、判数据范围（5.2.1 不再二次验签）。若网关只做「有则注入、不多问」，
 * 任何人 {@code curl -H 'X-User-Roles: SYS_ADMIN'} 就是系统管理员——比没有鉴权更危险，
 * 因为它看起来有鉴权。
 *
 * <p><b>401 不带业务码</b>：plan 6.1 的六个错误码里没有「未认证」这一档（40301 是「已认证但无权限」），
 * 而前端 {@code request.ts} 早已按 HTTP 401 分流（清态 + 跳登录、不读 body），
 * 故此处按 HTTP 语义返回空体 + {@code WWW-Authenticate}，不自创一个业务码。
 */
@DisplayName("4.1.3 网关 JWT 校验")
class JwtGatewayFilterTest {

    /** HS256 要求 ≥32 字节；两把密钥都够长，区别只在值。 */
    private static final String SECRET = "0123456789abcdef0123456789abcdef";
    private static final String OTHER_SECRET = "fedcba9876543210fedcba9876543210";

    /** 固定时钟：过期用例靠「签发时钟」与「校验时钟」错开 3 小时，不 sleep。 */
    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");

    private static final long USER_ID = 1006L;
    private static final List<String> ROLES = List.of("TEACHER", "MAJOR_LEADER");

    /** 令牌 claim 里的中文值（与 {@code sys_role.data_scope} 同源）。 */
    private static final String TOKEN_SCOPE = DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE.code();

    /**
     * 网关写入下游头的是 ASCII 枚举名。
     *
     * <p>真实链路实测（2026-12-01）：头传中文时下游收到 {@code ????+????}（hex {@code 3f3f...}），
     * 服务侧 {@code DataScope.of} 反查失败 → 所有业务请求 40301。{@code MockServerWebExchange}
     * 不经过 Netty 的头编码，所以只有这条断言能把这个坑钉住。
     */
    private static final String HEADER_SCOPE = DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE.name();

    /** 与实现常量分开写死：判据要求「白名单恰好两条」，引用实现常量就成了自证。 */
    private static final String LOGIN_PATH = "/api/v1/system/auth/login";
    private static final String HEALTH_PATH = "/actuator/health";

    private final JwtUtils jwtUtils = jwtUtils(SECRET, NOW);
    private final JwtGatewayFilter filter = new JwtGatewayFilter(providerOf(jwtUtils));

    // ------------------------------------------------------------------ 拒绝路径

    @Test
    @DisplayName("无令牌：401 且下游未被调用")
    void rejectsWithoutToken() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/system/users").build());
        GatewayFilterChain chain = mock(GatewayFilterChain.class);

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        // 判据原文：401 时下游未被调用——不是「返回了 401 但顺手转发了」
        verify(chain, never()).filter(any());
    }

    @Test
    @DisplayName("401 按 RFC 6750 带 WWW-Authenticate: Bearer")
    void challengeHeaderOnUnauthorized() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/system/users").build());

        filter.filter(exchange, mock(GatewayFilterChain.class)).block();

        assertThat(exchange.getResponse().getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE))
                .isEqualTo("Bearer");
    }

    @Test
    @DisplayName("非 Bearer 形态（Basic / 裸令牌）一律 401")
    void rejectsNonBearer() {
        for (String header : new String[]{"Basic dXNlcjpwYXNz", jwtUtils.issueAccessToken(USER_ID, ROLES, TOKEN_SCOPE)}) {
            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.get("/api/v1/system/users")
                            .header(HttpHeaders.AUTHORIZATION, header)
                            .build());
            GatewayFilterChain chain = mock(GatewayFilterChain.class);

            filter.filter(exchange, chain).block();

            assertThat(exchange.getResponse().getStatusCode())
                    .as("Authorization=%s 必须被拒", header)
                    .isEqualTo(HttpStatus.UNAUTHORIZED);
            verify(chain, never()).filter(any());
        }
    }

    @Test
    @DisplayName("过期令牌 401（有效期取自配置，不硬编码）")
    void rejectsExpired() {
        // 3 小时前签发、2 小时有效期 → 校验时钟下已过期
        String stale = jwtUtils(SECRET, NOW.minusSeconds(3 * 3600))
                .issueAccessToken(USER_ID, ROLES, TOKEN_SCOPE);
        MockServerWebExchange exchange = withBearer(stale);
        GatewayFilterChain chain = mock(GatewayFilterChain.class);

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(chain, never()).filter(any());
    }

    @Test
    @DisplayName("他密钥签发的令牌 401（防伪造）")
    void rejectsForgedSignature() {
        String forged = jwtUtils(OTHER_SECRET, NOW).issueAccessToken(USER_ID, ROLES, TOKEN_SCOPE);
        MockServerWebExchange exchange = withBearer(forged);

        filter.filter(exchange, mock(GatewayFilterChain.class)).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("刷新令牌不能当访问令牌用（否则免登录续期绕过 2 小时限制）")
    void rejectsRefreshToken() {
        MockServerWebExchange exchange = withBearer(jwtUtils.issueRefreshToken(USER_ID));

        filter.filter(exchange, mock(GatewayFilterChain.class)).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("令牌里的数据范围不在枚举内：401（否则头写不出去，只能注入空值蒙混）")
    void rejectsUnknownDataScope() {
        String token = jwtUtils.issueAccessToken(USER_ID, ROLES, "未定义范围");
        MockServerWebExchange exchange = withBearer(token);
        GatewayFilterChain chain = mock(GatewayFilterChain.class);

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(chain, never()).filter(any());
    }

    // ------------------------------------------------------------------ 放行路径

    @Test
    @DisplayName("有效令牌放行，并补 X-User-Id / X-User-Roles / X-User-Data-Scope")
    void forwardsWithIdentityHeaders() {
        MockServerWebExchange exchange = withBearer(accessToken());
        AtomicReference<ServerHttpRequest> forwarded = new AtomicReference<>();

        filter.filter(exchange, capturingChain(forwarded)).block();

        ServerHttpRequest request = forwarded.get();
        assertThat(request).as("下游必须被调用").isNotNull();
        assertThat(request.getHeaders().getFirst(AuthHeaders.USER_ID)).isEqualTo(String.valueOf(USER_ID));
        assertThat(request.getHeaders().getFirst(AuthHeaders.ROLES)).isEqualTo("TEACHER,MAJOR_LEADER");
        assertThat(request.getHeaders().getFirst(AuthHeaders.DATA_SCOPE)).isEqualTo(HEADER_SCOPE);
    }

    @Test
    @DisplayName("先剥客户端同名头：伪造 SYS_ADMIN 无效，下游只看到令牌里的身份")
    void stripsClientSuppliedIdentityHeaders() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/system/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken())
                        // 伪造三件套：不剥掉的话，服务侧（5.2.1 不二次验签）会直接采信
                        .header(AuthHeaders.USER_ID, "1")
                        .header(AuthHeaders.ROLES, "SYS_ADMIN")
                        .header(AuthHeaders.DATA_SCOPE, DataScope.ALL.code())
                        .build());
        AtomicReference<ServerHttpRequest> forwarded = new AtomicReference<>();

        filter.filter(exchange, capturingChain(forwarded)).block();

        HttpHeaders headers = forwarded.get().getHeaders();
        assertThat(headers.getFirst(AuthHeaders.USER_ID))
                .as("必须是令牌里的 id，不是客户端写的 1")
                .isEqualTo(String.valueOf(USER_ID));
        assertThat(headers.getFirst(AuthHeaders.ROLES))
                .as("伪造的 SYS_ADMIN 必须被丢弃")
                .isEqualTo("TEACHER,MAJOR_LEADER");
        assertThat(headers.getFirst(AuthHeaders.DATA_SCOPE))
                .as("伪造的「全部」必须被丢弃")
                .isEqualTo(HEADER_SCOPE);
    }

    @Test
    @DisplayName("令牌原文不透传下游（下游不需要，且多一处泄露面）")
    void doesNotForwardRawToken() {
        MockServerWebExchange exchange = withBearer(accessToken());
        AtomicReference<ServerHttpRequest> forwarded = new AtomicReference<>();

        filter.filter(exchange, capturingChain(forwarded)).block();

        assertThat(forwarded.get().getHeaders().getFirst(HttpHeaders.AUTHORIZATION)).isNull();
    }

    // ------------------------------------------------------------------ 白名单

    @Test
    @DisplayName("白名单放行：登录与健康检查无令牌也进下游")
    void allowsWhitelistedPaths() {
        for (String path : new String[]{LOGIN_PATH, HEALTH_PATH}) {
            MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.post(path).build());
            AtomicReference<ServerHttpRequest> forwarded = new AtomicReference<>();

            filter.filter(exchange, capturingChain(forwarded)).block();

            assertThat(forwarded.get()).as("%s 应放行", path).isNotNull();
        }
    }

    @Test
    @DisplayName("白名单恰好两条：不多放一条")
    void whitelistHasExactlyTwoPaths() {
        assertThat(JwtGatewayFilter.PUBLIC_PATHS).containsExactly(LOGIN_PATH, HEALTH_PATH);
    }

    @Test
    @DisplayName("内部端点：网关直接短路 403，下游一次都没被调用（tasks 4.2.4）")
    void blocksInternalPathsWithoutForwarding() {
        for (String path : JwtGatewayFilter.INTERNAL_PATHS) {
            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.put(path)
                            .header("Authorization", "Bearer " + accessToken())
                            .build());
            GatewayFilterChain chain = mock(GatewayFilterChain.class);

            // 带**有效**令牌也一样被拒：内部端点对任何用户都不开放，不是「登录了就能调」
            filter.filter(exchange, chain).block();

            assertThat(exchange.getResponse().getStatusCode())
                    .as("%s 是内部端点", path)
                    .isEqualTo(HttpStatus.FORBIDDEN);
            verify(chain, never()).filter(any());
        }
    }

    @Test
    @DisplayName("白名单外第三条路径无令牌即 401（证明上一条不是靠通配放行）")
    void rejectsThirdPath() {
        for (String path : new String[]{"/api/v1/system/users", "/api/v1/system/auth/me",
                "/api/v1/collection/tasks"}) {
            MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path).build());

            filter.filter(exchange, mock(GatewayFilterChain.class)).block();

            assertThat(exchange.getResponse().getStatusCode())
                    .as("%s 不在白名单", path)
                    .isEqualTo(HttpStatus.UNAUTHORIZED);
        }
    }

    @Test
    @DisplayName("白名单路径同样剥客户端身份头（不能借登录接口注入身份）")
    void stripsHeadersOnWhitelistedPathToo() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post(LOGIN_PATH)
                        .header(AuthHeaders.ROLES, "SYS_ADMIN")
                        .header(AuthHeaders.USER_ID, "1")
                        .build());
        AtomicReference<ServerHttpRequest> forwarded = new AtomicReference<>();

        filter.filter(exchange, capturingChain(forwarded)).block();

        assertThat(forwarded.get().getHeaders().getFirst(AuthHeaders.ROLES)).isNull();
        assertThat(forwarded.get().getHeaders().getFirst(AuthHeaders.USER_ID)).isNull();
    }

    // ------------------------------------------------------------------ 降级与顺序

    @Test
    @DisplayName("未配置 ti.jwt.secret 时 fail-closed：白名单外全拒，白名单仍放行")
    void failsClosedWithoutSecret() {
        JwtGatewayFilter noKey = new JwtGatewayFilter(providerOf(null));

        MockServerWebExchange guarded = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/system/users").build());
        noKey.filter(guarded, mock(GatewayFilterChain.class)).block();
        assertThat(guarded.getResponse().getStatusCode())
                .as("没有密钥就无法验签，只能拒绝——不能因为「验不了」而放行")
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        // 白名单不依赖密钥，仍须放行，否则「七服务可启动」之外的登录入口也被锁死
        MockServerWebExchange open = MockServerWebExchange.from(
                MockServerHttpRequest.post(LOGIN_PATH).build());
        AtomicReference<ServerHttpRequest> forwarded = new AtomicReference<>();
        noKey.filter(open, capturingChain(forwarded)).block();
        assertThat(forwarded.get()).isNotNull();
    }

    @Test
    @DisplayName("顺序晚于 traceId 过滤器：401 响应也要带 traceId")
    void runsAfterTraceId() {
        assertThat(filter.getOrder()).isGreaterThan(new TraceIdGatewayFilter().getOrder());
    }

    // ------------------------------------------------------------------ 夹具

    private static JwtUtils jwtUtils(String secret, Instant at) {
        JwtProperties properties = new JwtProperties();
        properties.setSecret(secret);
        properties.setIssuer("talentinsight");
        return new JwtUtils(properties, Clock.fixed(at, ZoneOffset.UTC));
    }

    private String accessToken() {
        return jwtUtils.issueAccessToken(USER_ID, ROLES, TOKEN_SCOPE);
    }

    private static MockServerWebExchange withBearer(String token) {
        return MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/system/users")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .build());
    }

    private static GatewayFilterChain capturingChain(AtomicReference<ServerHttpRequest> sink) {
        return exchange -> {
            sink.set(exchange.getRequest());
            return Mono.empty();
        };
    }

    @SuppressWarnings("unchecked")
    private static ObjectProvider<JwtUtils> providerOf(JwtUtils utils) {
        ObjectProvider<JwtUtils> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(utils);
        return provider;
    }
}
