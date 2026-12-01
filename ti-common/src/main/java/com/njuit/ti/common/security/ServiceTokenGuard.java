package com.njuit.ti.common.security;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

/**
 * 服务间令牌的校验点（tasks 4.2.3/4.2.4 的内部端点共用）。
 *
 * <p>抽成一个类而不是在每个端点里写三行 if：这类校验**漏一处就等于全线开放**，
 * 而漏掉的三行代码在 diff 里几乎看不出来。集中之后，「内部端点」与「调用了本类」可以
 * 用一次 grep 对齐。
 *
 * <p>三条判定：
 * <ol>
 *   <li>配置为空 → 拒（未开通 ≠ 不校验）；</li>
 *   <li>请求未带令牌 → 拒；</li>
 *   <li>令牌不等 → 拒。</li>
 * </ol>
 * 三种情况都回 {@code 40301}，且**不回显令牌值**——把收到的令牌写进错误消息，
 * 等于把它抄进日志与前端。
 *
 * <p>定时比较用 {@link java.security.MessageDigest#isEqual}：避免 {@code equals} 的短路
 * 让攻击者按响应时间逐字节猜出令牌。
 *
 * <p>对应 tasks §0.1 P-58（5.2 接管后本类保留为唯一校验点）。
 */
public final class ServiceTokenGuard {

    private ServiceTokenGuard() {
    }

    /**
     * @param configuredToken 配置 {@code ti.internal.token} 的值，可为空
     * @param presentedToken  请求头 {@link InternalHeaders#SERVICE_TOKEN} 的值，可为空
     * @throws BusinessException {@code NO_PERMISSION}：任一检查不通过
     */
    public static void verify(String configuredToken, String presentedToken) {
        if (configuredToken == null || configuredToken.isBlank()) {
            throw new BusinessException(ErrorCode.NO_PERMISSION,
                    "服务间令牌未配置（ti.internal.token），内部端点不可用");
        }
        if (presentedToken == null || presentedToken.isBlank()) {
            throw new BusinessException(ErrorCode.NO_PERMISSION,
                    "该端点仅供服务间调用，缺少 " + InternalHeaders.SERVICE_TOKEN + " 头");
        }
        // 长度不同直接拒，不进 isEqual（isEqual 对长度不同本身也返回 false，这里只省一次分配）
        if (configuredToken.length() != presentedToken.length()
                || !java.security.MessageDigest.isEqual(
                        configuredToken.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        presentedToken.getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "服务间令牌不正确");
        }
    }
}
