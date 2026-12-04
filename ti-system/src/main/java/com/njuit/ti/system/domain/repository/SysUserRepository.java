package com.njuit.ti.system.domain.repository;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.system.domain.SysUser;

import java.util.Optional;
import java.util.Set;

/**
 * 账号仓储端口（`sys_user` + `sys_user_role`；REQ-33、AC-40、BI-07）。
 *
 * <p>调用点：3.9.2 `UserRoleService`（6 角色分配、按角色判可见范围）、3.9.8 `OpLogService`
 * 的账号反查。账号与角色关联放在同一端口，因为它们**必须一起变更**：`sys_user_role`
 * 的写权限、唯一键（`uk_user_role`）与「一个账号至少一个角色」的约束都依附于账号，
 * 拆成两个端口就会出现「角色已写、账号没写」的中间态。
 *
 * <p>`findRoles` 返回 {@link RoleCode} 而不是 id 或字符串：角色是封闭集合（spec 4.1），
 * 数据范围与权限判定都按枚举走（3.9.2 判据「代码中不出现散落的角色名字符串」）。
 *
 * <p>`replaceRoles` 是**全量替换**，不是增量：授权界面上做的是「勾完提交」，
 * 增量接口会让「取消勾选」无法表达，而取消勾选恰恰是收回权限的唯一途径。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface SysUserRepository {

    /** 调用方：tasks 3.9.2（改角色前读取）、3.9.8（日志补用户名）。 */
    Optional<SysUser> findById(long userId);

    /** 调用方：tasks 3.9.2 / 登录链路（按登录名定位账号，登录名已归一）。 */
    Optional<SysUser> findByUsername(String username);

    /**
     * 新建或整体回写账号（主键为空即新建，实现侧回填 id）。
     *
     * <p>调用方：tasks 3.9.2（新增账号 / 启停 / 改密）。
     */
    SysUser save(SysUser user);

    /** 调用方：tasks 3.9.2（构造 `AuthContext` 的角色集）。 */
    Set<RoleCode> findRoles(long userId);

    /**
     * 全部账号（tasks 4.7.2 的账号列表）。
     *
     * <p>没有分页参数：本期账号总量是「校内几十人」量级，分页在接口层切片即可；Phase 5 换 SQL
     * 分页时只改适配器，端口不必先长出一个没人用的 `page/size`。
     */
    java.util.List<SysUser> findAll();

    /**
     * 全量替换账号角色（先删后插）。
     *
     * <p>调用方：tasks 3.9.2（6 角色分配）。
     */
    void replaceRoles(long userId, Set<RoleCode> roles);

    /**
     * 新建账号并授予首批角色，**一个事务**（tasks 4.7.4 / D-41）。
     *
     * <p>调用方：tasks 4.7.4（`UserService.createWithRoles`）。
     *
     * <p><b>为什么建号不能复用 {@link #replaceRoles}：</b>新账号从空集开始授权，这里本来就没有
     * 「旧角色」要清——走 replace 等于让建号整体依赖一项它一行也用不到的 DELETE 权限；
     * 该权限一旦缺失（V2 只授 SELECT/INSERT/UPDATE），建号会以 `50000` 失败，而账号已经落库、
     * 角色零行，留下违反 REQ-33 的半个账号（2026-12-03 实测）。
     *
     * <p><b>为什么事务放在实现层而不是应用层：</b>账号与角色的写入必须一起成功或一起失败，
     * 而这两条语句都落在本端口内；把边界放在实现层的单个方法上，既不需要跨仓储的分布式事务，
     * 也不会让应用服务为了事务而被 CGLIB 代理（本项目的服务类是 final）。
     */
    SysUser saveWithRoles(SysUser user, Set<RoleCode> roles);
}
