package com.njuit.ti.common.crypto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 4.4.18 / NFR-12：密钥加解密的直接契约（2026-12-05 补）。
 *
 * <p><b>这组用例补的是一个"被上层守卫遮住"的契约。</b>变异验证时把
 * {@code encrypt} 里「未配密钥就抛」改成「未配就返回明文」，`AiConfigWriterTest`
 * 六例仍全绿——因为写入口自己先做了 {@code requireCipherFor}。结果是
 * <b>两道防线只有一道被测</b>：哪天有人删掉写入口的守卫（看起来多余），
 * 明文落库这条路就完全没人拦。
 *
 * <p>三条不可退让的性质：
 * <ol>
 *   <li><b>未配 {@code TI_SECRET_KEY} 必须抛</b>，不能返回明文、不能返回 null 装作成功
 *       ——后者是最坏的一种：调用方以为加密成功，库里躺着明文；</li>
 *   <li><b>同明文两次加密结果不同</b>（IV 随机）——否则"两个账号用了同一把密钥"
 *       会从密文相等直接看出来；</li>
 *   <li><b>密文改一位必须解密失败</b>——这是选 GCM 而非 CBC 的全部理由：
 *       半截解出来的密钥会被当成真密钥发出去，表现为"页面显示已配置、调用一直 401"。</li>
 * </ol>
 */
@DisplayName("4.4.18 密钥加解密契约（NFR-12、REQ-49）")
class AesGcmCipherTest {

    private static final String SECRET = "unit-test-secret-key";
    private static final String PLAIN = "sk-live-abcdef1234567890";

    @Test
    @DisplayName("往返：加密后能解回原文")
    void roundTrip() {
        AesGcmCipher cipher = AesGcmCipher.fromSecret(SECRET);

        String encrypted = cipher.encrypt(PLAIN);

        assertThat(encrypted).isNotBlank().isNotEqualTo(PLAIN);
        assertThat(cipher.decrypt(encrypted)).isEqualTo(PLAIN);
    }

    @Test
    @DisplayName("未配 TI_SECRET_KEY：isAvailable=false，encrypt 抛异常而不是返回明文")
    void unavailableRefusesToEncrypt() {
        AesGcmCipher none = AesGcmCipher.fromSecret(null);

        assertThat(none.isAvailable()).isFalse();
        assertThatThrownBy(() -> none.encrypt(PLAIN))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(AesGcmCipher.ENV_SECRET_KEY);
        // 空白串与 null 等价：环境变量设成空字符串在容器里很常见
        assertThat(AesGcmCipher.fromSecret("   ").isAvailable()).isFalse();
    }

    @Test
    @DisplayName("同明文两次加密得到不同密文（IV 随机，密文相等会泄露「用了同一把密钥」）")
    void ivIsRandomPerCall() {
        AesGcmCipher cipher = AesGcmCipher.fromSecret(SECRET);

        String first = cipher.encrypt(PLAIN);
        String second = cipher.encrypt(PLAIN);

        assertThat(first).isNotEqualTo(second);
        assertThat(cipher.decrypt(first)).isEqualTo(PLAIN);
        assertThat(cipher.decrypt(second)).isEqualTo(PLAIN);
    }

    @Test
    @DisplayName("密文被改一位：解密失败（GCM 完整性；不退化成「解出半截当密钥用」）")
    void tamperedCipherTextFails() {
        AesGcmCipher cipher = AesGcmCipher.fromSecret(SECRET);
        String encrypted = cipher.encrypt(PLAIN);
        // 改动最后一个字符（落在认证标签上）
        char last = encrypted.charAt(encrypted.length() - 1);
        String tampered = encrypted.substring(0, encrypted.length() - 1) + (last == 'A' ? 'B' : 'A');

        assertThatThrownBy(() -> cipher.decrypt(tampered))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("换过 TI_SECRET_KEY：旧密文解不开（按「密钥不可用」降级，不是把密文当密钥发出去）")
    void differentSecretCannotDecrypt() {
        String encrypted = AesGcmCipher.fromSecret(SECRET).encrypt(PLAIN);
        AesGcmCipher other = AesGcmCipher.fromSecret("another-secret");

        assertThatThrownBy(() -> other.decrypt(encrypted))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("空白输入返回 null/空串：区分「不设置」与「设为空串」")
    void blankMeansNotSet() {
        AesGcmCipher cipher = AesGcmCipher.fromSecret(SECRET);

        assertThat(cipher.encrypt(null)).isNull();
        assertThat(cipher.encrypt("  ")).isNull();
        assertThat(cipher.decrypt(null)).isEmpty();
        assertThat(cipher.decrypt(" ")).isEmpty();
    }

    @Test
    @DisplayName("任意长度口令都能派生（短口令不报「长度不足」，由 SHA-256 归一为 256 位）")
    void anyLengthSecretWorks() {
        AesGcmCipher shortOne = AesGcmCipher.fromSecret("a");
        AesGcmCipher longOne = AesGcmCipher.fromSecret(SECRET.repeat(20));

        assertThat(shortOne.isAvailable()).isTrue();
        assertThat(shortOne.decrypt(shortOne.encrypt(PLAIN))).isEqualTo(PLAIN);
        assertThat(longOne.decrypt(longOne.encrypt(PLAIN))).isEqualTo(PLAIN);
    }
}
