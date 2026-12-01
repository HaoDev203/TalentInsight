package com.njuit.ti.system.domain.repository;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.domain.SysRole;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link SysRoleRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>唯一键 `uk_role_code`：六个角色码是封闭集合（spec 4.1），重复插入按 40901 拒。
 *
 * <p>种子数据的六个角色由用例显式 `insert`，替身不内置一份——内置就等于在测试代码里
 * 又抄了一遍 `R__seed.sql`，将来种子改了口径（例如某角色换数据范围）时，
 * 用例仍按旧值自证通过。
 */
public final class InMemorySysRoleRepository implements SysRoleRepository {

    private final Map<RoleCode, SysRole> rows = new EnumMap<>(RoleCode.class);
    private long sequence = 0;

    public SysRole insert(SysRole role) {
        if (rows.containsKey(role.code())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "角色码重复（UK-34）：" + role.code().code());
        }
        SysRole saved = new SysRole(++sequence, role.code(), role.name(), role.roleClass(), role.dataScope());
        rows.put(saved.code(), saved);
        return saved;
    }

    @Override
    public Optional<SysRole> findByCode(RoleCode code) {
        return Optional.ofNullable(rows.get(code));
    }

    @Override
    public List<SysRole> findAll() {
        return new ArrayList<>(rows.values());
    }

    /** 清空已存角色与自增序号（{@code @SpringBootTest} 的上下文在测试类之间复用，必须能复位）。 */
    public InMemorySysRoleRepository clear() {
        rows.clear();
        sequence = 0;
        return this;
    }
}
