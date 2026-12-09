package com.njuit.ti.common.crypto;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 模型访问密钥的对称加解密（spec NFR-12、REQ-49；tasks 4.4.18）。
 *
 * <p><b>算法选择：AES-256/GCM。</b>GCM 同时给机密性与完整性——密文被改一位就会解密失败，
 * 而 CBC 那种「改了也能解出半截」的形态在这里最危险：解出来的半截密钥会被当成真密钥发出去，
 * 表现为「配置页显示已配置、调用一直 401」，排查成本极高。
 *
 * <p><b>密钥派生：SHA-256(环境变量原文)。</b>不要求运维提供恰好 32 字节的 Base64——
 * 那种要求在实际部署里最常见的结局是「随手敲一串短口令」，然后在启动时报密钥长度不足。
 * 用 SHA-256 派生既能接受任意长度口令，也不会因为口令偏短而退化安全性（输出恒为 256 位）。
 *
 * <p><b>未配置时不假装可用。</b>{@link #isAvailable()} 为 false 时 {@link #encrypt} 直接抛异常，
 * 由调用方翻成「密钥加密密钥未配置」的 40001。**绝不退回明文存储**——那是把
 * 「少配一个环境变量」变成「密钥永久留在库里」。
 *
 * <p><b>密文格式：</b>{@code Base64(IV(12) || ciphertext+tag)}，单列可存进
 * {@code sys_param.param_value VARCHAR(500)}（密钥原文通常 <100 字符，密文 <200 字符）。
 */
public final class AesGcmCipher {

    /** 部署期环境变量名；写在这里是为了让「缺的是哪个变量」只有一处答案。 */
    public static final String ENV_SECRET_KEY = "TI_SECRET_KEY";

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;

    /** null 表示未配置——用字段而不是抛构造异常，让「读到配置页」在未配密钥时仍然可用。 */
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    private AesGcmCipher(SecretKeySpec key) {
        this.key = key;
    }

    /**
     * 从环境变量原文构造。
     *
     * @param secret 环境变量 {@code TI_SECRET_KEY} 的值；null / 空白表示未配置
     */
    public static AesGcmCipher fromSecret(String secret) {
        if (secret == null || secret.isBlank()) {
            return new AesGcmCipher(null);
        }
        try {
            byte[] derived = MessageDigest.getInstance("SHA-256")
                    .digest(secret.getBytes(StandardCharsets.UTF_8));
            return new AesGcmCipher(new SecretKeySpec(derived, "AES"));
        } catch (Exception e) {
            // SHA-256 是 JDK 必备算法，走到这里说明运行环境本身有问题，不能静默降级成明文
            throw new IllegalStateException("密钥派生失败（SHA-256 不可用）", e);
        }
    }

    /** 是否具备加解密能力（即部署时是否配了 {@code TI_SECRET_KEY}）。 */
    public boolean isAvailable() {
        return key != null;
    }

    /**
     * 加密。
     *
     * @param plain 明文；空白返回 null（表示「不设置」，与「设为空串」区分）
     * @return Base64 密文
     * @throws IllegalStateException 未配置密钥时——**不返回明文，也不返回 null 装作成功**
     */
    public String encrypt(String plain) {
        if (plain == null || plain.isBlank()) {
            return null;
        }
        if (!isAvailable()) {
            throw new IllegalStateException(
                    "密钥加密密钥未配置：" + ENV_SECRET_KEY + " 为空，拒绝以明文存储");
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));

            byte[] combined = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new IllegalStateException("密钥加密失败：" + e.getClass().getSimpleName(), e);
        }
    }

    /**
     * 解密。
     *
     * @param cipherText Base64 密文；空白返回空串（未配置的状态）
     * @throws IllegalStateException 未配密钥、密文损坏、或**换过 {@code TI_SECRET_KEY}**
     *         ——调用方应据此按「密钥不可用」降级，而不是把密文当密钥发出去
     */
    public String decrypt(String cipherText) {
        if (cipherText == null || cipherText.isBlank()) {
            return "";
        }
        if (!isAvailable()) {
            throw new IllegalStateException(
                    "密钥加密密钥未配置：" + ENV_SECRET_KEY + " 为空，无法解密已存密钥");
        }
        try {
            byte[] combined = Base64.getDecoder().decode(cipherText);
            if (combined.length <= IV_LENGTH) {
                throw new IllegalArgumentException("密文长度不足");
            }
            byte[] iv = new byte[IV_LENGTH];
            System.arraycopy(combined, 0, iv, 0, IV_LENGTH);
            byte[] encrypted = new byte[combined.length - IV_LENGTH];
            System.arraycopy(combined, IV_LENGTH, encrypted, 0, encrypted.length);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (Exception e) {
            // GCM 校验失败最常见的两种原因是「换了 TI_SECRET_KEY」和「密文被改」
            throw new IllegalStateException(
                    "密钥解密失败（可能已更换 " + ENV_SECRET_KEY + " 或密文损坏）", e);
        }
    }
}
