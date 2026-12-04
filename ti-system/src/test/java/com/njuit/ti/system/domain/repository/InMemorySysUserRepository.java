package com.njuit.ti.system.domain.repository;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.domain.SysUser;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * {@link SysUserRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>唯一键 `uk_user_name (username, is_deleted)`：登录名按 `SysUser.normalizeUsername`
 * 归一后判重（大小写与空白差异不该建出两个账号，否则同一人有两个登录入口）。
 *
 * <p>`replaceRoles` 是**全量替换**并做防御性复制：调用方传进来的 `Set` 之后若被改动，
 * 不应影响已保存的授权——那是「授了权又被悄悄收回」这类问题的源头。
 */
public final class InMemorySysUserRepository implements SysUserRepository {

    private final Map<Long, SysUser> rows = new LinkedHashMap<>();
    private final Map<Long, Set<RoleCode>> roles = new LinkedHashMap<>();
    private long sequence = 0;

    @Override
    public Optional<SysUser> findById(long userId) {
        return Optional.ofNullable(rows.get(userId));
    }

    @Override
    public Optional<SysUser> findByUsername(String username) {
        String key = SysUser.normalizeUsername(username);
        for (SysUser user : rows.values()) {
            if (user.username().equals(key)) {
                return Optional.of(user);
            }
        }
        return Optional.empty();
    }

    @Override
    public SysUser save(SysUser user) {
        if (user == null) {
            throw new IllegalArgumentException("账号不能为空");
        }
        if (user.id() == null) {
            assertUsernameAbsent(0L, user);
            SysUser saved = new SysUser(++sequence, user.username(), user.displayName(),
                    user.passwordHash(), user.dept(), user.city());
            rows.put(saved.id(), saved);
            return saved;
        }
        assertUsernameAbsent(user.id(), user);
        rows.put(user.id(), user);
        return user;
    }

    @Override
    public Set<RoleCode> findRoles(long userId) {
        return Set.copyOf(roles.getOrDefault(userId, Set.of()));
    }

    @Override
    public java.util.List<SysUser> findAll() {
        return java.util.List.copyOf(rows.values());
    }

    /** 清空已存账号、角色与自增序号（{@code @SpringBootTest} 的上下文在测试类之间复用，必须能复位）。 */
    public InMemorySysUserRepository clear() {
        rows.clear();
        roles.clear();
        sequence = 0;
        return this;
    }

    @Override
    public void replaceRoles(long userId, Set<RoleCode> newRoles) {
        if (!rows.containsKey(userId)) {
            throw new IllegalArgumentException("账号不存在：" + userId);
        }
        if (newRoles == null || newRoles.isEmpty()) {
            throw new IllegalArgumentException("账号至少需要一个角色（REQ-33）");
        }
        roles.put(userId, Set.copyOf(new LinkedHashSet<>(newRoles)));
    }

    /** 建号 + 首批授（tasks 4.7.4 / D-41）：与 MyBatis 实现同一语义——只追加，不做 DELETE。 */
    @Override
    public SysUser saveWithRoles(SysUser user, Set<RoleCode> newRoles) {
        if (newRoles == null || newRoles.isEmpty()) {
            throw new IllegalArgumentException("账号至少需要一个角色（REQ-33）");
        }
        SysUser saved = save(user);
        Set<RoleCode> merged = new LinkedHashSet<>(roles.getOrDefault(saved.id(), Set.of()));
        merged.addAll(newRoles);
        roles.put(saved.id(), Set.copyOf(merged));
        return saved;
    }

    private void assertUsernameAbsent(long selfId, SysUser candidate) {
        for (SysUser existing : rows.values()) {
            if (existing.id() == selfId) {
                continue;
            }
            if (existing.username().equals(candidate.username())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "登录名已存在（UK-33）：" + candidate.username());
            }
        }
    }
}
