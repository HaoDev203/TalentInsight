package com.njuit.ti.system.interfaces;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.common.web.PageQuery;
import com.njuit.ti.system.application.UserRoleService;
import com.njuit.ti.system.application.UserService;
import com.njuit.ti.system.domain.SeparationOfDutyValidator;
import com.njuit.ti.system.domain.SysUser;
import com.njuit.ti.system.interfaces.dto.RoleAssignRequest;
import com.njuit.ti.system.interfaces.dto.UserPageVO;
import com.njuit.ti.system.interfaces.dto.UserRequest;
import com.njuit.ti.system.interfaces.dto.UserStatusRequest;
import com.njuit.ti.system.interfaces.dto.UserVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 账号维护接口（tasks 4.7.2；SCN-09、REQ-33/34、AC-40、plan 6.2、7.1）。
 *
 * <p><b>没有 `DELETE`</b>：停用才是本系统的「删账号」（入口是 {@code PUT /{id}/status}，
 * 2026-12-04 补：此前 `SysUser.disable()` 在领域层存在但无人调用，账号建出来就永远启用）。
 * 物理删会让 `sys_op_log`、`job_title`、`perm_request` 里的操作人失去指向，审计链断在那个人身上。
 *
 * <p><b>角色分配两次校验、缺一不可</b>：先走 2.4.18 的持有冲突（三员分立，`40901` + 约束码），
 * 再走 3.9.2 的全量替换（账号至少一个角色）。顺序不能反——先写后校验会在被拒时留下半个授权，
 * 而「刚才那个 409 到底改没改」是最难查的一类问题。
 *
 * <p>权限按 spec 4.4「用户与角色维护」行：只给系统管理员 ●，其余五角色皆 —。
 * 授权申请与二级审批不在这里（`/system/perm-requests` 归 3.9.4 的 PermissionApprovalService），
 * 二者是两条线：本接口是「直接维护」，申请通道是「跨三员的授权」。
 */
@RestController
@RequestMapping("/api/v1/system/users")
public class UserController {

    private static final RoleCode[] ADMINS = {RoleCode.SYS_ADMIN};

    private final UserService userService;
    private final UserRoleService roleService;
    private final SeparationOfDutyValidator sod;

    public UserController(UserService userService, UserRoleService roleService,
                          SeparationOfDutyValidator sod) {
        this.userService = userService;
        this.roleService = roleService;
        this.sod = sod;
    }

    /** 账号列表（分页）。 */
    @GetMapping
    public ApiResponse<UserPageVO> list(AuthContext auth,
                                        @RequestParam(value = "page", required = false) Integer page,
                                        @RequestParam(value = "size", required = false) Integer size) {
        auth.requireAnyRole(ADMINS);
        PageQuery query = PageQuery.of(page, size);
        List<SysUser> all = userService.list();
        int from = (int) Math.min(query.offset(), all.size());
        int to = Math.min(from + query.size(), all.size());
        List<UserVO> rows = new ArrayList<>(to - from);
        for (SysUser user : all.subList(from, to)) {
            rows.add(UserVO.of(user, roleService.rolesOf(user.id())));
        }
        return ApiResponse.ok(new UserPageVO(rows, all.size()));
    }

    /** 新建账号；返回体键名按 plan 6.2 原文 `{userId}`。 */
    @PostMapping
    public ApiResponse<Map<String, Long>> create(AuthContext auth,
                                                 @Valid @RequestBody(required = false) UserRequest request) {
        auth.requireAnyRole(ADMINS);
        if (request == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "账号信息必填");
        }
        Set<RoleCode> roles = parseRoles(request.roles());
        // 空集合由 createWithRoles 在写库前拒（40001）；同一约束不在此处再写一遍，避免文案两处漂移
        sod.validateHolding(roleService.heldPermissions(roles));
        // 建号走「只插不删」（D-41）：新账号从空集授权，不该依赖 sys_user_role 的 DELETE 权限；
        // 账号与首次角色在同一个事务里，角色写失败则账号一并回滚（P-69 的半个账号不可复现）
        SysUser saved = userService.createWithRoles(request.username(), request.displayName(),
                request.password(), request.dept(), request.city(), roles);
        return ApiResponse.ok(Map.of("userId", saved.id()));
    }

    /**
     * 全量替换账号角色。
     *
     * <p>空集合由仓储拒绝（「账号至少一个角色」，REQ-33）——这里不预判，避免同一约束两处写、
     * 两处文案漂移。
     */
    @PutMapping("/{id}/roles")
    public ApiResponse<Void> assignRoles(AuthContext auth,
                                         @PathVariable long id,
                                         @RequestBody(required = false) RoleAssignRequest request) {
        auth.requireAnyRole(ADMINS);
        if (request == null || request.roles() == null || request.roles().isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "roles 必填（全量替换，至少一个）");
        }
        Set<RoleCode> target = parseRoles(request.roles());
        // 40901 + 约束码：三员分立是「保存被拒」，不是「参数不合法」
        sod.validateHolding(roleService.heldPermissions(target));
        try {
            roleService.assignRoles(id, target);
        } catch (IllegalArgumentException e) {
            // 账号不存在 / 角色集为空走的是仓储的入参校验，属用户填错 → 40001，不是 50000
            throw new BusinessException(ErrorCode.PARAM_INVALID, "%s", e.getMessage());
        }
        return ApiResponse.ok(null);
    }

    /**
     * 启用 / 停用账号（REQ-33、AC-40：停用是「删账号」的唯一形态）。
     *
     * <p><b>为什么必须有 `PUT /{id}/status`</b>：此前 `SysUser.disable()` 在领域层早就存在，
     * 但没有任何接口调用它——账号一旦建出来就永远启用，管理员只能改角色、不能收回登录能力。
     * 缺的不是状态字段，是一个入口。
     *
     * <p><b>两条保护规则（停用方向才判，启用方向一律放行）</b>：
     * <ol>
     *   <li><b>超级管理员不可停用</b>（D-37：{@code SYS_ADMIN} 即超管）。停用后没有任何账号
     *       能重建它——建号、授权、改状态全部要求 {@code SYS_ADMIN}，锁在门外就再也进不来；</li>
     *   <li><b>不能停用自己</b>：即使当前账号不是超管，停自己会让「刚点完就掉线」变成一次
     *       无法回滚的操作（令牌虽仍在有效期内，但下次登录必被拒）。</li>
     * </ol>
     *
     * <p><b>错误码用 40001 而不是 40901</b>：前端把 40901 一律渲染成「三员分立角色冲突」，
     * 用 40901 会让「不许停用超管」显示成「你踩了 SOF-HOLD-xx」，指错方向。按「请求不被接受」
     * 落 40001，文案自己把原因说清。
     */
    @PutMapping("/{id}/status")
    public ApiResponse<UserVO> changeStatus(AuthContext auth,
                                            @PathVariable long id,
                                            @RequestBody(required = false) UserStatusRequest request) {
        auth.requireAnyRole(ADMINS);
        if (request == null || request.enabled() == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "enabled 必填（true=启用，false=停用）");
        }
        boolean enabled = request.enabled();
        if (!enabled) {
            // 先判「停自己」：超管停自己时，这句比「系统管理员不可停用」更贴近他正在做的事
            if (id == auth.userId()) {
                throw new BusinessException(ErrorCode.PARAM_INVALID, "不能停用当前登录的账号");
            }
            if (roleService.rolesOf(id).contains(RoleCode.SYS_ADMIN)) {
                throw new BusinessException(ErrorCode.PARAM_INVALID,
                        "系统管理员是超级管理员，不允许停用（D-37）：%s", id);
            }
        }
        SysUser saved = userService.changeStatus(id, enabled);
        return ApiResponse.ok(UserVO.of(saved, roleService.rolesOf(id)));
    }

    /**
     * 角色码解析。
     *
     * <p>未知角色码一律 `40001` 并**回显原值**：静默忽略会让「我把教师写成了 teacher」这种
     * 大小写错误变成「保存成功但没生效」，而界面上看不出任何异常。
     */
    private static Set<RoleCode> parseRoles(Set<String> raw) {
        Set<RoleCode> parsed = EnumSet.noneOf(RoleCode.class);
        if (raw == null) {
            return parsed;
        }
        Set<String> unknown = new LinkedHashSet<>();
        for (String code : raw) {
            if (code == null || code.isBlank()) {
                continue;
            }
            String normalized = code.trim().toUpperCase(Locale.ROOT);
            RoleCode matched = null;
            for (RoleCode candidate : RoleCode.values()) {
                if (candidate.name().equals(normalized)) {
                    matched = candidate;
                    break;
                }
            }
            if (matched == null) {
                unknown.add(code);
            } else {
                parsed.add(matched);
            }
        }
        if (!unknown.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "未知角色码：%s（可选 %s）", unknown, List.of(RoleCode.values()));
        }
        return parsed;
    }
}
