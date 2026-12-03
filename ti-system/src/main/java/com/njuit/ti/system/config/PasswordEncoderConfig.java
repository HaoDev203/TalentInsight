package com.njuit.ti.system.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 口令哈希配置（tasks 5.2.7；plan 7.4「密码 BCrypt」、AC-40）。
 *
 * <p><b>strength 显式写 10</b>：{@code new BCryptPasswordEncoder()} 的默认强度随库版本走，
 * 判据要求「显式写出」，把口径钉在代码里而不是依赖第三方默认值。
 * 不降强度（单测里用 4 是为了跑得快，生产登录是低频操作，几十毫秒不值得用离线爆破成本换）。
 *
 * <p><b>不写进 {@code R__seed}</b>：种子脚本只放 BCrypt 哈希（非明文），
 * 初始口令由部署脚本注入、首次登录后应改。哈希本身不是明文口令，
 * 保留它是「先把项目跑起来」的最小前提——删掉引导账号，登录链路当场不可用。
 */
@Profile("!test")
@Configuration
public class PasswordEncoderConfig {

    /** 与 {@code BCryptPasswordEncoder} 默认强度同值，但显式声明。 */
    public static final int STRENGTH = 10;

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(STRENGTH);
    }
}
