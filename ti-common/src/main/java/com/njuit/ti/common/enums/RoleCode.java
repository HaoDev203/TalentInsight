package com.njuit.ti.common.enums;

/**
 * 系统角色（`db-design` §6.2.7 {@code sys_role.code}；spec 4.1 六角色、D-02、D-27）。
 *
 * <p>{@code code()} 是**英文常量**（写进 {@code sys_role.code}、进 JWT 与 {@code @PreAuthorize}），
 * 与其余枚举「code = DB 中文值」的约定相反——这是刻意的：角色码要出现在注解与令牌里，
 * 中文选项当字符串常量既难读也易被编辑器改写。中文名走 {@link #displayName()}，
 * 与 {@code sys_role.name} 同值。
 *
 * <p>六角色是封闭集合（spec 4.1），但**不要在本枚举里写死 role_class 与 data_scope**：
 * 那是 {@code sys_role} 的列，由种子数据维护；写在这里等于把同一事实存两份，改一处必然漏另一处。
 *
 * <p>对应 tasks 2.3.14。
 */
public enum RoleCode {

    SYS_ADMIN("系统管理员"),
    SEC_ADMIN("安全管理员"),
    AUDITOR("审计员"),
    MAJOR_LEADER("专业负责人"),
    TEACHER("教师"),
    DATA_ANALYST("数据分析员");

    private final String displayName;

    RoleCode(String displayName) {
        this.displayName = displayName;
    }

    /** 角色码，写入 {@code sys_role.code}（英文常量）。 */
    public String code() {
        return name();
    }

    /** 中文名，与 {@code sys_role.name} 同值。 */
    public String displayName() {
        return displayName;
    }
}
