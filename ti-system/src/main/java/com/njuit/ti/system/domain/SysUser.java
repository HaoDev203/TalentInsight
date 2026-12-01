package com.njuit.ti.system.domain;

import com.njuit.ti.common.enums.UserStatus;

import java.time.LocalDateTime;
import java.util.Locale;

/**
 * 账号（`db-design` §6.2.7 {@code sys_user}；REQ-33、plan 7.1）。
 *
 * <p><b>登录名归一化后再定唯一</b>：去首尾空白 + 转小写。{@code Admin} 与 {@code admin} 若被当成
 * 两个账号，唯一索引（{@code UK-33}）也拦不住这种重复——索引比的是原值，人比的是「看起来一样」。
 *
 * <p><b>密码只收 60 位 BCrypt 串</b>（{@code CK-69}）：长度 + {@code $2a$/$2b$/$2y$} 前缀双判。
 * 只判长度不够——60 个 {@code x} 也能过长度检查，但那显然不是哈希。明文在校验这一步就被挡回去，
 * 「明文不可赋值」不是靠约定，而是构造期就过不去。
 *
 * <p><b>本类不判断角色</b>：三员分立（BI-07）的校验归 2.4.17 校验器，两个任务互相调用会成环
 * （v4.16 的 C2 订正）。账号只知道自己是谁，不知道能干什么。
 *
 * <p><b>停用而非删除</b>：{@code sys_op_log} 要能指回操作人，删账号等于给审计日志留悬空引用。
 *
 * <p>对应 tasks 2.3.14。
 */
public final class SysUser {

    private final Long id;
    private final String username;
    private final String displayName;
    private final String dept;
    private final String city;

    private String passwordHash;
    private UserStatus status;
    private LocalDateTime lastLoginAt;
    private LocalDateTime pwdUpdatedAt;

    public SysUser(Long id, String username, String displayName, String passwordHash,
                   String dept, String city) {
        this.id = id;
        this.username = normalizeUsername(username);
        this.displayName = requireText(displayName, "姓名不能为空");
        this.passwordHash = requireBcrypt(passwordHash);
        this.dept = trimToNull(dept);
        this.city = trimToNull(city);
        this.status = UserStatus.ENABLED;
    }

    /** 改密：同样只接受 BCrypt 串，并记改密时间（{@code pwd_updated_at}）。 */
    public void changePassword(String newPasswordHash) {
        this.passwordHash = requireBcrypt(newPasswordHash);
        this.pwdUpdatedAt = LocalDateTime.now();
    }

    public void recordLogin(LocalDateTime at) {
        this.lastLoginAt = requireArg(at, "登录时刻不能为空");
    }

    public void disable() {
        this.status = UserStatus.DISABLED;
    }

    public void enable() {
        this.status = UserStatus.ENABLED;
    }

    public Long id() {
        return id;
    }

    public String username() {
        return username;
    }

    public String displayName() {
        return displayName;
    }

    public String passwordHash() {
        return passwordHash;
    }

    public String dept() {
        return dept;
    }

    public String city() {
        return city;
    }

    public UserStatus status() {
        return status;
    }

    public LocalDateTime lastLoginAt() {
        return lastLoginAt;
    }

    public LocalDateTime pwdUpdatedAt() {
        return pwdUpdatedAt;
    }

    /** 登录名归一：去空白 + 小写（{@code UK-33} 的领域侧前提）。 */
    public static String normalizeUsername(String username) {
        String text = requireText(username, "登录名不能为空（UK-33）");
        return text.toLowerCase(Locale.ROOT);
    }

    private static String requireBcrypt(String hash) {
        String text = requireText(hash, "密码哈希不能为空（明文不可赋值）");
        boolean bcrypt = text.length() == 60
                && (text.startsWith("$2a$") || text.startsWith("$2b$") || text.startsWith("$2y$"));
        if (!bcrypt) {
            throw new IllegalArgumentException("密码必须是 60 位 BCrypt 串（CK-69），明文不可赋值");
        }
        return text;
    }

    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    private static String requireText(String value, String message) {
        String text = trimToNull(value);
        if (text == null) {
            throw new IllegalArgumentException(message);
        }
        return text;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
