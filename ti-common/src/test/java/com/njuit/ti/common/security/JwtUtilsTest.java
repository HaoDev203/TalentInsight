package com.njuit.ti.common.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 1.2.10：签发/解析/过期/篡改四类用例（plan 7.4）。
 *
 * <p>过期用固定 {@link Clock} 而不是 {@code Thread.sleep}：sleep 让测试变慢且不稳定，
 * 而 JWT 的有效期判断本就只依赖「当前时刻」这一个入参，注入时钟即可精确验证。
 *
 * <p>篡改分两种，失败原因不同，不能只测一种：改载荷 → 签名对不上；改签名 → 密钥对不上。
 */
@DisplayName("1.2 公共能力 · JWT 签发与解析")
class JwtUtilsTest {

    /** 41 字节：满足 HS256 的 256 位下限，又不至于让 jjwt 自动升级到 HS384。 */
    private static final String SECRET = "ti-dev-only-secret-key-please-override-32";

    private static JwtProperties props() {
        JwtProperties properties = new JwtProperties();
        properties.setSecret(SECRET);
        return properties;
    }

    private static JwtProperties props(String secret) {
        JwtProperties properties = new JwtProperties();
        properties.setSecret(secret);
        return properties;
    }

    @Test
    @DisplayName("签发后能解析回原值：userId / roles / dataScope 三项齐全")
    void issuesAndParsesClaims() {
        JwtUtils jwt = new JwtUtils(props());

        String token = jwt.issueAccessToken(1001L, List.of("TEACHER", "ADMIN"), "INTERNAL");
        Claims claims = jwt.parse(token);

        assertThat(claims.get("userId", String.class)).isEqualTo("1001");
        assertThat(claims.get("roles", List.class)).containsExactly("TEACHER", "ADMIN");
        assertThat(claims.get("dataScope", String.class)).isEqualTo("INTERNAL");
        assertThat(jwt.isAccessToken(claims)).isTrue();
        assertThat(jwt.isRefreshToken(claims)).isFalse();
    }

    @Test
    @DisplayName("过期令牌解析抛 ExpiredJwtException —— 不是返回空 Claims")
    void rejectsExpiredToken() {
        Clock issuedAt = Clock.fixed(Instant.parse("2026-11-23T02:30:00Z"), ZoneOffset.UTC);
        String token = new JwtUtils(props(), issuedAt).issueAccessToken(1001L, List.of("TEACHER"), "INTERNAL");

        Clock threeHoursLater = Clock.fixed(issuedAt.instant().plus(Duration.ofHours(3)), ZoneOffset.UTC);
        JwtUtils laterParser = new JwtUtils(props(), threeHoursLater);

        assertThatThrownBy(() -> laterParser.parse(token)).isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    @DisplayName("有效期取自配置而非硬编码：改配置即改失效时刻")
    void honoursConfiguredTtl() {
        JwtProperties shortLived = props();
        shortLived.setAccessTtl(Duration.ofMinutes(1));
        Clock issuedAt = Clock.fixed(Instant.parse("2026-11-23T02:30:00Z"), ZoneOffset.UTC);
        String token = new JwtUtils(shortLived, issuedAt).issueAccessToken(1L, List.of("TEACHER"), "INTERNAL");

        Claims claims = new JwtUtils(shortLived, issuedAt).parse(token);
        assertThat(claims.getExpiration()).isEqualTo(java.util.Date.from(issuedAt.instant().plus(Duration.ofMinutes(1))));
    }

    @Test
    @DisplayName("篡改载荷 → 签名校验失败")
    void rejectsTamperedPayload() {
        JwtUtils jwt = new JwtUtils(props());
        String token = jwt.issueAccessToken(1001L, List.of("TEACHER"), "INTERNAL");

        String[] parts = token.split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        String forgedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.replace("1001", "9001").getBytes(StandardCharsets.UTF_8));
        String forged = parts[0] + "." + forgedPayload + "." + parts[2];

        assertThatThrownBy(() -> jwt.parse(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("篡改签名 → 签名校验失败")
    void rejectsTamperedSignature() {
        JwtUtils jwt = new JwtUtils(props());
        String token = jwt.issueAccessToken(1001L, List.of("TEACHER"), "INTERNAL");

        String[] parts = token.split("\\.");
        char[] signature = parts[2].toCharArray();
        signature[0] = signature[0] == 'A' ? 'B' : 'A';
        String forged = parts[0] + "." + parts[1] + "." + new String(signature);

        assertThatThrownBy(() -> jwt.parse(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("换一套密钥签发的令牌解析失败 —— 密钥隔离，不能跨环境复用令牌")
    void rejectsTokenSignedByAnotherKey() {
        String token = new JwtUtils(props("another-dev-only-secret-key-at-least-32b")).issueAccessToken(1L, List.of("A"), "ALL");

        assertThatThrownBy(() -> new JwtUtils(props()).parse(token)).isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("密钥短于 256 位直接拒绝 —— 启动期暴露，而不是签出弱令牌")
    void rejectsTooShortSecret() {
        assertThatThrownBy(() -> new JwtUtils(props("too-short")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32");
    }

    @Test
    @DisplayName("刷新令牌与访问令牌可区分，且刷新令牌有效期更长")
    void distinguishesRefreshFromAccess() {
        JwtUtils jwt = new JwtUtils(props());

        String access = jwt.issueAccessToken(1L, List.of("TEACHER"), "INTERNAL");
        String refresh = jwt.issueRefreshToken(1L);

        assertThat(jwt.isRefreshToken(jwt.parse(refresh))).isTrue();
        assertThat(jwt.isAccessToken(jwt.parse(access))).isTrue();
        assertThat(jwt.parse(refresh).getExpiration()).isAfter(jwt.parse(access).getExpiration());
    }
}
