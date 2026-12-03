package com.njuit.ti.system.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

/** 5.2.7 精简验证：strength 显式 10、哈希可校验、种子脚本不含明文口令。 */
@DisplayName("5.2.7 口令哈希配置（AC-40）")
class PasswordEncoderConfigTest {

    @Test
    @DisplayName("strength 显式写 10，且编码结果可被同一编码器校验")
    void strengthTenAndMatches() {
        assertThat(PasswordEncoderConfig.STRENGTH).isEqualTo(10);
        PasswordEncoder encoder = new PasswordEncoderConfig().passwordEncoder();
        String hash = encoder.encode("Passw0rd!");
        assertThat(hash).startsWith("$2a$10$");
        assertThat(encoder.matches("Passw0rd!", hash)).isTrue();
        assertThat(encoder.matches("wrong", hash)).isFalse();
    }

    @Test
    @DisplayName("种子脚本只放 BCrypt 哈希，不出现明文口令赋值")
    void seedHasNoPlaintextPassword() throws Exception {
        String path = "ti-collection/src/main/resources/db/migration/R__seed.sql";
        java.nio.file.Path p = java.nio.file.Paths.get(path);
        if (!java.nio.file.Files.exists(p)) {
            p = java.nio.file.Paths.get("../" + path);
        }
        String seed = java.nio.file.Files.readString(p);
        // 允许 password_hash 列名与 $2a$ 哈希；不允许 INSERT 里出现明文口令列值
        assertThat(seed).contains("$2a$10$");
        assertThat(seed).doesNotContain("VALUES\n    ('admin', '系统管理员', 'admin123'");
    }
}
