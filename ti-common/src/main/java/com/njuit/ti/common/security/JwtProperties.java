package com.njuit.ti.common.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * JWT 配置项（tasks 1.2.11：有效期取自配置而非硬编码）。
 *
 * <p>前缀 {@code ti.jwt}。密钥必须由环境变量注入，<b>不进仓库</b>——写死在 yml 里的密钥
 * 等于把签发能力公开，任何拿到源码的人都能伪造任意角色。
 */
@ConfigurationProperties(prefix = "ti.jwt")
public class JwtProperties {

    /** HS256 要求至少 256 位；不足时启动即失败（见 {@link JwtUtils} 构造器）。 */
    private String secret;

    /** 访问令牌有效期，plan 7.4 明确为 2 小时。 */
    private Duration accessTtl = Duration.ofHours(2);

    /**
     * 刷新令牌有效期。
     *
     * <p><b>plan 7.4 只写了「2 小时 + 刷新令牌」，未定义刷新令牌时长。</b>
     * 此处 7 天为建议值，待确认后以配置覆盖——不把它当作已定需求。
     */
    private Duration refreshTtl = Duration.ofDays(7);

    /** 签发者标识，解析时校验，避免多环境之间令牌串用。 */
    private String issuer = "talentinsight";

    public String getSecret() {
        return secret;
    }

    public void setSecret(String secret) {
        this.secret = secret;
    }

    public Duration getAccessTtl() {
        return accessTtl;
    }

    public void setAccessTtl(Duration accessTtl) {
        this.accessTtl = accessTtl;
    }

    public Duration getRefreshTtl() {
        return refreshTtl;
    }

    public void setRefreshTtl(Duration refreshTtl) {
        this.refreshTtl = refreshTtl;
    }

    public String getIssuer() {
        return issuer;
    }

    public void setIssuer(String issuer) {
        this.issuer = issuer;
    }
}
