package com.njuit.ti.system.interfaces;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.system.domain.SysRole;
import com.njuit.ti.system.domain.repository.SysRoleRepository;
import com.njuit.ti.system.interfaces.dto.RoleVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * 角色查询接口（tasks 4.7.2；SCN-09、REQ-33、AC-40、plan 6.2）。
 *
 * <p><b>只读</b>：六个角色是 spec 4.1 定死的枚举，不是可维护的数据——新增角色意味着矩阵增行、
 * `PermissionCode` 增值、`RoleClass` 重新归类，三件事都不是一个 `POST /roles` 能承担的。
 * 可维护的只有「账号 ↔ 角色」的分配（{@link UserController#assignRoles}）。
 *
 * <p>直接用仓储而不是套一层服务：这里没有编排、没有状态、没有跨聚合规则，套一层只是多一个
 * 转发方法。等到真正有「角色维护」需求时再引入服务，那时才有东西可编排。
 */
@RestController
@RequestMapping("/api/v1/system/roles")
public class RoleController {

    private static final RoleCode[] ADMINS = {RoleCode.SYS_ADMIN};

    private final SysRoleRepository roles;

    public RoleController(SysRoleRepository roles) {
        this.roles = roles;
    }

    /** 六角色清单（含类别与数据范围，供授权界面渲染）。 */
    @GetMapping
    public ApiResponse<List<RoleVO>> list(AuthContext auth) {
        auth.requireAnyRole(ADMINS);
        List<SysRole> all = roles.findAll();
        List<RoleVO> rows = new ArrayList<>(all.size());
        for (SysRole role : all) {
            rows.add(RoleVO.of(role));
        }
        return ApiResponse.ok(rows);
    }
}
