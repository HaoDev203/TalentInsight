package com.njuit.ti.common.enums;

import java.util.Optional;

/**
 * 角色类别（`db-design` §6.2.7 {@code sys_role.role_class}，约束 {@code ck_role_71}；BI-07）。
 *
 * <p>四值是**三员分立**的物理落点：系统管理 / 安全管理 / 审计三类两两互斥，
 * 同一账号不得同时持有任意两类（BI-07）。「业务」是第四类，不参与分立——
 * 专业负责人、教师、数据分析员都属于业务类，互相兼任不违反三员分立。
 *
 * <p>判「是否属于三员」用 {@link #isSeparationOfDuties()}：把「哪三类互斥」写成方法，
 * 而不是让调用方散着写 {@code == SYSTEM || == SECURITY || == AUDIT}——
 * 后者一旦漏一类，冲突检测就静默放过。
 *
 * <p>对应 tasks 2.3.14。
 */
public enum RoleClass {

    SYSTEM("系统管理"),
    SECURITY("安全管理"),
    AUDIT("审计"),
    BUSINESS("业务");

    private final String code;

    RoleClass(String code) {
        this.code = code;
    }

    /** DB 存储值，与 {@code ck_role_71} 逐字一致。 */
    public String code() {
        return code;
    }

    /** 是否属于三员分立中的一类（业务类返回 false）。 */
    public boolean isSeparationOfDuties() {
        return this != BUSINESS;
    }

    /**
     * 按 DB 存储值反查（中文值与表上的 CHECK 约束逐字一致）。
     *
     * <p>与 {@link DataScope#of(String)} 同一约定：未知取值返回空，由调用方决定拒绝还是兜底。
     */
    public static Optional<RoleClass> of(String code) {
        if (code == null) {
            return Optional.empty();
        }
        for (RoleClass value : values()) {
            if (value.code.equals(code)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
