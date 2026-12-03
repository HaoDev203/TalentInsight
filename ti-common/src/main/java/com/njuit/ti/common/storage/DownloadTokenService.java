package com.njuit.ti.common.storage;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;

/**
 * 短时下载令牌（tasks 5.4.3；AC-30「避免直链裸奔」）。
 *
 * <p><b>为什么不把磁盘路径 base64 进令牌</b>：那样令牌既是下载凭据又泄露了存储路径，
 * 而且没有过期校验（TTL 只是响应里的一个数字，服务端从不看）。这里改成
 * {@code exp|path|HMAC} 的<b>自校验</b>令牌：过期、篡改、无令牌三种都回 {@code 40301}，
 * 服务端不存表、跨服务可验（各服务用同一密钥）。
 *
 * <p>密钥来自配置 {@code ti.storage.download-secret}；未配置时用一个开发默认值，
 * 注释里明确生产必须外置——课程项目不引入密钥管理系统，但也不把密钥写死当生产方案。
 */
public final class DownloadTokenService {

    private static final String DEFAULT_DEV_SECRET = "ti-local-dev-only-change-me";

    private final byte[] secret;
    private final Clock clock;

    public DownloadTokenService() {
        this(DEFAULT_DEV_SECRET, Clock.systemUTC());
    }

    public DownloadTokenService(String secret) {
        this(secret, Clock.systemUTC());
    }

    /** 可注入时钟：测试用固定 {@link Clock} 前移时间验证过期，不需要 sleep。 */
    public DownloadTokenService(String secret, Clock clock) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("下载令牌密钥不能为空");
        }
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.clock = clock;
    }

    /** 签发带 TTL 的令牌。 */
    public FileStorage.DownloadTicket issue(String storagePath, Duration ttl) {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("下载令牌 TTL 必须为正");
        }
        long expiresAt = clock.instant().plus(ttl).getEpochSecond();
        String payload = expiresAt + "|" + storagePath;
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(
                (payload + "|" + hmac(payload)).getBytes(StandardCharsets.UTF_8));
        return new FileStorage.DownloadTicket(token, "/api/v1/files/" + token, expiresAt);
    }

    /**
     * 校验并取回相对存储路径。
     *
     * @throws BusinessException {@code 40301}：无令牌、格式非法、已过期、签名不符
     */
    public String verify(String token) {
        if (token == null || token.isBlank()) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "缺少下载令牌");
        }
        String payloadWithSig;
        try {
            payloadWithSig = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "下载令牌格式非法");
        }
        int lastPipe = payloadWithSig.lastIndexOf('|');
        int firstPipe = payloadWithSig.indexOf('|');
        if (firstPipe <= 0 || lastPipe <= firstPipe) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "下载令牌格式非法");
        }
        String payload = payloadWithSig.substring(0, lastPipe);
        String signature = payloadWithSig.substring(lastPipe + 1);
        if (!MessageDigest.isEqual(signature.getBytes(StandardCharsets.UTF_8),
                hmac(payload).getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "下载令牌签名不符");
        }
        long expiresAt;
        try {
            expiresAt = Long.parseLong(payload.substring(0, payload.indexOf('|')));
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "下载令牌格式非法");
        }
        if (clock.instant().getEpochSecond() >= expiresAt) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "下载令牌已过期");
        }
        return payload.substring(payload.indexOf('|') + 1);
    }

    private String hmac(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("无法计算下载令牌签名", e);
        }
    }
}
