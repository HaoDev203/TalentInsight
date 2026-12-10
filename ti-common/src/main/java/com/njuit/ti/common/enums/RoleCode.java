package com.njuit.ti.common.enums;

/**
 * 系统角色（`db-design` §6.2.7 {@code sys_role.code}；spec 4.1 五角色、D-02、D-27）。
 *
 * <p>{@code code()} 是**英文常量**（写进 {@code sys_role.code}、进 JWT 与 {@code @PreAuthorize}），
 * 与其余枚举「code = DB 中文值」的约定相反——这是刻意的：角色码要出现在注解与令牌里，
 * 中文选项当字符串常量既难读也易被编辑器改写。中文名走 {@link #displayName()}，
 * 与 {@code sys_role.name} 同值。
 *
 * <p><b>v3.22 起 {@code SEC_ADMIN}（安全管理员）已删除</b>（spec 4.1 用户裁决 2026-12-10）：
 * 六角色收缩为五角色，`sys_role` 中该行由 `V19` 清掉、`sec` 账号软删。
 * <b>但 {@code RoleClass.SECURITY} 与 {@code CoreDuty.SECURITY} 保留</b>——三员分立（BI-07）
 * 条款未撤，撤的只是「有角色能持有该类别」；恢复角色时只需在这里加回一个枚举值。
 * 删枚举值而不是留 {@code @Deprecated}：角色码会进 JWT，留着就会允许签发一个
 * 系统里已不存在的角色，`sys_role` 与枚举随即分叉。
 *
 * <p>角色是封闭集合（spec 4.1），但**不要在本枚举里写死 role_class 与 data_scope**：
 * 那是 {@code sys_role} 的列，由种子数据维护；写在这里等于把同一事实存两份，改一处必然漏另一处。
 *
 * <p>对应 tasks 2.3.14。
 */
public enum RoleCode {

    SYS_ADMIN("系统管理员"),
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
