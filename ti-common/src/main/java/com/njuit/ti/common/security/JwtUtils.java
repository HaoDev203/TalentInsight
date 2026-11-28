package com.njuit.ti.common.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * JWT 签发与解析（tasks 1.2.11、plan 7.4）。
 *
 * <p><b>放在 {@code ti-common} 而非网关</b>：网关只负责验签，令牌由 system 服务签发。
 * 两处各写一份实现，最典型的后果是「签发端带 {@code dataScope}、校验端不认识该字段」，
 * 于是数据范围形同虚设（BI-08）。
 *
 * <p>三条实现纪律：
 * <ol>
 *   <li>有效期来自 {@link JwtProperties}，不硬编码；</li>
 *   <li>密钥不足 256 位直接抛异常——弱点必须在启动期暴露，不能签出「看起来正常」的弱令牌；</li>
 *   <li>解析失败一律抛 {@code JwtException}，<b>不返回空 Claims</b>。返回 {@code null} 会让调用方
 *       把「无效令牌」当成「匿名用户」，是最危险的静默降级。</li>
 * </ol>
 */
public class JwtUtils {

    public static final String CLAIM_USER_ID = "userId";
    public static final String CLAIM_ROLES = "roles";
    public static final String CLAIM_DATA_SCOPE = "dataScope";
    public static final String CLAIM_TOKEN_TYPE = "tokenType";

    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    /** HS256 的最小密钥长度（字节）。短于它，签名强度不成立。 */
    private static final int MIN_SECRET_BYTES = 32;

    private final SecretKey key;
    private final JwtProperties properties;
    private final Clock clock;

    public JwtUtils(JwtProperties properties) {
        this(properties, Clock.systemUTC());
    }

    /**
     * @param clock 解析时用于判定过期；测试注入固定时钟即可精确验证有效期，无需 sleep
     */
    public JwtUtils(JwtProperties properties, Clock clock) {
        this.properties = Objects.requireNonNull(properties, "JwtProperties 不能为 null");
        this.clock = Objects.requireNonNull(clock, "Clock 不能为 null");

        String secret = properties.getSecret();
        int length = secret == null ? 0 : secret.getBytes(StandardCharsets.UTF_8).length;
        if (length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "ti.jwt.secret 至少需要 " + MIN_SECRET_BYTES + " 字节（256 位），当前 " + length
                            + " 字节。HS256 的密钥短于 256 位等同于没有签名。");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public String issueAccessToken(long userId, List<String> roles, String dataScope) {
        return build(userId, roles, dataScope, TYPE_ACCESS, properties.getAccessTtl());
    }

    /**
     * 刷新令牌只带用户标识，<b>不带角色与数据范围</b>。
     *
     * <p>刷新时重新查库取当前权限，而不是沿用签发时的快照——否则权限被收回后，
     * 用户仍可用旧刷新令牌换出带旧权限的新访问令牌。
     */
    public String issueRefreshToken(long userId) {
        return build(userId, List.of(), null, TYPE_REFRESH, properties.getRefreshTtl());
    }

    /**
     * 解析并验签。
     *
     * @throws io.jsonwebtoken.ExpiredJwtException  已过期
     * @throws io.jsonwebtoken.JwtException         签名不符、格式非法、签发者不符
     */
    public Claims parse(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .requireIssuer(properties.getIssuer())
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public boolean isAccessToken(Claims claims) {
        return TYPE_ACCESS.equals(claims.get(CLAIM_TOKEN_TYPE, String.class));
    }

    public boolean isRefreshToken(Claims claims) {
        return TYPE_REFRESH.equals(claims.get(CLAIM_TOKEN_TYPE, String.class));
    }

    private String build(long userId, List<String> roles, String dataScope, String tokenType, java.time.Duration ttl) {
        Date issuedAt = Date.from(clock.instant());
        Date expiresAt = Date.from(clock.instant().plus(ttl));
        String subject = String.valueOf(userId);

        return Jwts.builder()
                .issuer(properties.getIssuer())
                .subject(subject)
                // userId 存字符串：JWT 里的数字在跨语言解析时同样有精度与类型歧义，
                // 而标识类字段不需要参与算术，字符串最稳。
                .claim(CLAIM_USER_ID, subject)
                .claim(CLAIM_ROLES, roles == null ? List.of() : roles)
                .claim(CLAIM_DATA_SCOPE, dataScope)
                .claim(CLAIM_TOKEN_TYPE, tokenType)
                .id(UUID.randomUUID().toString())
                .issuedAt(issuedAt)
                .expiration(expiresAt)
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }
}
