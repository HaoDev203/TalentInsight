package com.njuit.ti.system.domain;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleClass;
import com.njuit.ti.common.enums.RoleCode;

/**
 * 角色（`db-design` §6.2.7 {@code sys_role}；spec 4.1 六角色、D-02、REQ-34）。
 *
 * <p>一个角色 = 角色码 + 中文名 + **角色类别**（三员分立的物理落点）+ **数据范围**。
 * 后两项必须成对存在：只知道「审计员」却不知道「日志只读」，权限判断就只能写死在代码里。
 *
 * <p>本类不校验「类别与角色码是否匹配」：六个角色的 {@code role_class}/{@code data_scope}
 * 是种子数据（{@code R__seed.sql}），领域层再写一份映射就成了两处事实。
 * 三员分立的**冲突检测**（同一账号不得跨两类）在 2.4.17 校验器，不在角色本身——
 * 角色不知道自己被谁持有。
 *
 * <p>对应 tasks 2.3.14。
 */
public final class SysRole {

    private final Long id;
    private final RoleCode code;
    private final String name;
    private final RoleClass roleClass;
    private final DataScope dataScope;

    public SysRole(Long id, RoleCode code, String name, RoleClass roleClass, DataScope dataScope) {
        this.id = id;
        this.code = requireArg(code, "角色码不能为空（spec 4.1 六角色）");
        this.name = requireText(name, "角色名不能为空");
        this.roleClass = requireArg(roleClass, "角色类别不能为空（CK-71，三员分立依据）");
        this.dataScope = requireArg(dataScope, "数据范围不能为空（CK-72）");
    }

    /** 是否属于三员分立中的一类（借道 {@link RoleClass#isSeparationOfDuties()}，不重复判据）。 */
    public boolean separationOfDuties() {
        return roleClass.isSeparationOfDuties();
    }

    public Long id() {
        return id;
    }

    public RoleCode code() {
        return code;
    }

    public String name() {
        return name;
    }

    public RoleClass roleClass() {
        return roleClass;
    }

    public DataScope dataScope() {
        return dataScope;
    }

    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    private static String requireText(String value, String message) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }
}
