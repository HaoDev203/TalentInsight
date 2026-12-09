package com.njuit.ti.system.domain;

/**
 * 口令强度口径（spec REQ-51、AC-76/77；tasks 5.2.7、3.9.12）。
 *
 * <p><b>为什么要有这个类。</b>建号（{@code UserService}）与本人改密（{@code PasswordChangeService}）
 * 都要判「长度 8~64」，两处各写一遍必然漂移，而漂移的表现极其隐蔽——**建号能设 6 位、
 * 改密却报「太短」**，使用者只会记住「这系统有时不让我设密码」。口径写在一个地方，
 * 引用点就只剩「调它」这一个动作。
 *
 * <p><b>只判长度，不判复杂度</b>：spec 与原文都没有字符类别要求（大写/数字/符号），
 * 加一条没有依据的规则会让既有账号改密时突然被拒——那是需求变更，不是实现自由。
 *
 * <p><b>首尾空白裁掉再判</b>：与建号一致（`rawPassword.trim()`）。不裁的话「复制粘贴带空格」
 * 会变成两个不同口令，而使用者看到的是一串看不见的字符——这类故障没法靠界面解释清楚。
 *
 * <p><b>抛 {@code IllegalArgumentException} 而不是 {@code BusinessException}</b>：
 * 领域层不认识 web 层的错误码（依赖方向只允许 interfaces → application → domain）；
 * 由应用层翻成 {@code 40001}，与 {@link SysUser} 的构造校验同一套做法。
 */
public final class PasswordPolicy {

    /** 与 `sys_user.password_hash` 的 `char(60)` 无关：这是明文长度，BCrypt 之后恒为 60 位。 */
    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 64;

    private PasswordPolicy() {
    }

    /**
     * 校验并归一（去首尾空白）。
     *
     * @param rawPassword 明文口令
     * @param label       该口令在句子里的叫法（「初始口令」/「新口令」），用于拼出可直接展示的文案
     * @return 去掉首尾空白后的口令
     * @throws IllegalArgumentException 为空或长度不在 {@value #MIN_LENGTH}~{@value #MAX_LENGTH} 之间
     */
    public static String require(String rawPassword, String label) {
        String name = (label == null || label.isBlank()) ? "口令" : label;
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new IllegalArgumentException(name + "必填");
        }
        String password = rawPassword.trim();
        if (password.length() < MIN_LENGTH || password.length() > MAX_LENGTH) {
            throw new IllegalArgumentException(String.format("%s长度需在 %d~%d 之间",
                    name, MIN_LENGTH, MAX_LENGTH));
        }
        return password;
    }
}
