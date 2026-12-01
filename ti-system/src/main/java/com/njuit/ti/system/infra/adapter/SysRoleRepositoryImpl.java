package com.njuit.ti.system.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleClass;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.system.domain.SysRole;
import com.njuit.ti.system.domain.repository.SysRoleRepository;
import com.njuit.ti.system.infra.mapper.SysRoleMapper;
import com.njuit.ti.system.infra.po.SysRolePO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import org.springframework.context.annotation.Profile;

/**
 * {@link SysRoleRepository} 的 MySQL 实现（tasks 5.1.6）。
 *
 * <p>角色表是**只读的种子数据**（`R__seed.sql` 六个角色），本适配器因此不提供写方法——
 * 端口也只有两个查询。角色的增删属于需求变更，不该由界面驱动。
 */
@Profile("!test")
@Repository
public class SysRoleRepositoryImpl implements SysRoleRepository {

    private final SysRoleMapper roles;

    public SysRoleRepositoryImpl(SysRoleMapper roles) {
        this.roles = roles;
    }

    @Override
    public Optional<SysRole> findByCode(RoleCode code) {
        return Optional.ofNullable(roles.selectOne(Wrappers.<SysRolePO>query().eq("code", code.code())))
                .map(SysRoleRepositoryImpl::toDomain);
    }

    @Override
    public List<SysRole> findAll() {
        return roles.selectList(Wrappers.<SysRolePO>query().orderByAsc("id"))
                .stream().map(SysRoleRepositoryImpl::toDomain).toList();
    }

    private static SysRole toDomain(SysRolePO po) {
        // 三个枚举都按 DB 中文值反查；查不到即数据被改坏（ck_role_71/72 本应拦住），
        // 这里显式抛出而不是给默认值，否则权限判定会拿到一个「猜出来」的数据范围。
        RoleClass roleClass = RoleClass.of(po.roleClass)
                .orElseThrow(() -> new IllegalStateException("sys_role.role_class 非法：" + po.roleClass));
        DataScope dataScope = DataScope.of(po.dataScope)
                .orElseThrow(() -> new IllegalStateException("sys_role.data_scope 非法：" + po.dataScope));
        return new SysRole(po.id, RoleCode.valueOf(po.code), po.name, roleClass, dataScope);
    }
}
