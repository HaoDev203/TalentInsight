package com.njuit.ti.system.domain.repository;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.system.domain.SysRole;

import java.util.List;
import java.util.Optional;

/**
 * 角色仓储端口（`sys_role`；spec 4.1 六角色、D-02/D-27）。
 *
 * <p>调用点：3.9.2 `UserRoleService`（按角色码取 `data_scope`）、3.9.4
 * `PermissionApprovalService`（校验申请的角色是否存在）。
 *
 * <p>**数据范围从这张表读，不写死在枚举里**：`sys_role.data_scope` 是 spec 4.1 的
 * 事实载体，`RoleCode` 枚举只承载「六个角色码」这一封闭集合。若把范围写成
 * `switch (角色)`，改一次策略就要改代码发版，而 `RoleCode` 的 javadoc 也明确写了
 * 「不要在本枚举里写死 role_class 与 data_scope」。
 *
 * <p>只读端口：角色的增删由种子数据维护（`R__seed.sql`，6 个固定值），运行期没有创建入口。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface SysRoleRepository {

    /** 调用方：tasks 3.9.2（授权时取目标角色的数据范围）。 */
    Optional<SysRole> findByCode(RoleCode code);

    /** 调用方：tasks 3.9.2（六角色逐一断言，AC-40）。 */
    List<SysRole> findAll();
}
