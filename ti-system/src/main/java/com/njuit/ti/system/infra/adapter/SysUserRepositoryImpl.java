package com.njuit.ti.system.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.enums.UserStatus;
import com.njuit.ti.system.domain.SysUser;
import com.njuit.ti.system.domain.repository.SysUserRepository;
import com.njuit.ti.system.infra.mapper.SysRoleMapper;
import com.njuit.ti.system.infra.mapper.SysUserMapper;
import com.njuit.ti.system.infra.mapper.SysUserRoleMapper;
import com.njuit.ti.system.infra.po.SysRolePO;
import com.njuit.ti.system.infra.po.SysUserPO;
import com.njuit.ti.system.infra.po.SysUserRolePO;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.context.annotation.Profile;

/**
 * {@link SysUserRepository} 的 MySQL 实现（tasks 5.1.6）。
 *
 * <p><b>账号与角色在同一个适配器里</b>：{@code sys_user_role} 的写权限依附于账号（见端口注释），
 * 拆成两个实现会让 {@link #save} 与 {@link #replaceRoles} 分属不同事务边界，
 * 出现「角色写进去了、账号没写」的中间态。
 *
 * <p><b>逻辑删除是全局配置给的</b>（{@code logic-delete-field: isDeleted}）：
 * 这里的每条查询都不写 {@code is_deleted = 0}，由 MyBatis-Plus 自动追加；
 * 手写反而会在 {@code updateById} 时漏掉，让停用/删除的账号重新可查。
 *
 * <p>枚举在这里翻译：DB 存中文 code（{@code UserStatus.of}），角色表存英文枚举名（{@code RoleCode.name()}）。
 * 翻译只发生在这一层，领域对象拿到的永远是枚举。
 */
@Profile("!test")
@Repository
public class SysUserRepositoryImpl implements SysUserRepository {

    private final SysUserMapper users;
    private final SysRoleMapper roles;
    private final SysUserRoleMapper links;

    public SysUserRepositoryImpl(SysUserMapper users, SysRoleMapper roles, SysUserRoleMapper links) {
        this.users = users;
        this.roles = roles;
        this.links = links;
    }

    @Override
    public Optional<SysUser> findById(long userId) {
        return Optional.ofNullable(users.selectById(userId)).map(SysUserRepositoryImpl::toDomain);
    }

    @Override
    public Optional<SysUser> findByUsername(String username) {
        return Optional
                .ofNullable(users.selectOne(Wrappers.<SysUserPO>query().eq("username", username)))
                .map(SysUserRepositoryImpl::toDomain);
    }

    @Override
    public SysUser save(SysUser user) {
        SysUserPO po = toPo(user);
        if (user.id() == null) {
            users.insert(po);
            return toDomain(users.selectById(po.id));
        }
        users.updateById(po);
        return user;
    }

    @Override
    public Set<RoleCode> findRoles(long userId) {
        // 两段查而不是 join：角色表只有六行且全在内存缓存里也够快，
        // 而 join 的列名在 PO 上不存在，只能手写 resultMap——为六行数据不值。
        List<SysUserRolePO> rows = links.selectList(Wrappers.<SysUserRolePO>query().eq("user_id", userId));
        Set<RoleCode> result = new LinkedHashSet<>();
        for (SysUserRolePO row : rows) {
            SysRolePO role = roles.selectById(row.roleId);
            if (role == null) {
                // 关联行指向不存在的角色：说明种子数据被改过，显式失败而不是静默跳过，
                // 否则该账号会以「零角色」身份登录，权限判定全部落空却不报错。
                throw new IllegalStateException("sys_user_role 指向不存在的角色：" + row.roleId);
            }
            result.add(RoleCode.valueOf(role.code));
        }
        return result;
    }

    @Override
    public List<SysUser> findAll() {
        return users.selectList(Wrappers.<SysUserPO>query().orderByAsc("id"))
                .stream().map(SysUserRepositoryImpl::toDomain).toList();
    }

    @Override
    @Transactional
    public void replaceRoles(long userId, Set<RoleCode> roleCodes) {
        links.delete(Wrappers.<SysUserRolePO>query().eq("user_id", userId));
        for (RoleCode code : roleCodes) {
            SysUserRolePO link = new SysUserRolePO();
            link.userId = userId;
            link.roleId = roleIdOf(code);
            links.insert(link);
        }
    }

    /**
     * 建号 + 首批授一个事务（tasks 4.7.4 / D-41）。
     *
     * <p>不做 DELETE，因此不需要 `sys_user_role` 的 DELETE 权限——建号从空集授权时，
     * 「先删」本来就是空转，却会把整个动作绑到一项它用不到的权限上（P-69 的 50000）。
     * 两条语句在同一事务里：授权失败则账号一并回滚，不留零角色的半个账号。
     */
    @Override
    @Transactional
    public SysUser saveWithRoles(SysUser user, Set<RoleCode> roleCodes) {
        SysUser saved = save(user);
        insertMissingLinks(saved.id(), roleCodes);
        return saved;
    }

    /** 只补差集：已持有的角色跳过，重放（例如重试一次失败的请求）不会撞 `uk_user_role`。 */
    private void insertMissingLinks(long userId, Set<RoleCode> roleCodes) {
        Set<Long> held = new HashSet<>();
        for (SysUserRolePO row : links.selectList(Wrappers.<SysUserRolePO>query().eq("user_id", userId))) {
            held.add(row.roleId);
        }
        for (RoleCode code : roleCodes) {
            long roleId = roleIdOf(code);
            if (held.contains(roleId)) {
                continue;
            }
            SysUserRolePO link = new SysUserRolePO();
            link.userId = userId;
            link.roleId = roleId;
            links.insert(link);
        }
    }

    /** 角色码 → 主键；缺种子显式失败，不在关联表里写一个指向不存在角色的行。 */
    private long roleIdOf(RoleCode code) {
        SysRolePO role = roles.selectOne(Wrappers.<SysRolePO>query().eq("code", code.code()));
        if (role == null) {
            throw new IllegalStateException("sys_role 缺角色种子：" + code.code() + "（R__seed.sql 六个角色）");
        }
        return role.id;
    }

    // --- 映射 ---

    private static SysUser toDomain(SysUserPO po) {
        SysUser user = new SysUser(po.id, po.username, po.displayName, po.passwordHash, po.dept, po.city);
        if (UserStatus.of(po.status).orElse(UserStatus.ENABLED) == UserStatus.DISABLED) {
            user.disable();
        }
        if (po.lastLoginAt != null) {
            user.recordLogin(po.lastLoginAt);
        }
        return user;
    }

    private static SysUserPO toPo(SysUser user) {
        SysUserPO po = new SysUserPO();
        po.id = user.id();
        po.username = user.username();
        po.displayName = user.displayName();
        po.passwordHash = user.passwordHash();
        po.dept = user.dept();
        po.city = user.city();
        po.status = user.status().code();
        po.lastLoginAt = user.lastLoginAt();
        po.pwdUpdatedAt = user.pwdUpdatedAt();
        po.isDeleted = 0;
        return po;
    }
}
