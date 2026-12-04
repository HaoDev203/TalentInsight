package com.njuit.ti.system.application;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.domain.SysUser;
import com.njuit.ti.system.domain.repository.SysUserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 账号维护（tasks 4.7.2；SCN-09、REQ-33、AC-40、plan 6.2、7.1）。
 *
 * <p><b>没有删除</b>：停用（{@code SysUser.disable()}）才是本系统的「删账号」——物理删会让
 * `sys_op_log`、`job_title`、`perm_request` 里的操作人失去指向，审计链断在那个人身上。
 *
 * <p><b>口令只在这里落地一次</b>：入参是明文、落库是 BCrypt 串，编码只经 {@link PasswordEncoder}。
 * 若接口层自己 `new BCryptPasswordEncoder()`，测试与生产的强度参数会分叉，而分叉只表现为
 * 「线上登录慢一点」，没人会去查。
 *
 * <p><b>`IllegalArgumentException` 在这里翻成 40001</b>：登录名/姓名/口令的必填由领域构造器承担
 * （{@code UK-33}、{@code CK-69}），全局兜底会把用户填错报成 50000。
 */
@Service
public final class UserService {

    /** `sys_user.password_hash` 能存 BCrypt 串；明文长度上限防止有人把整段 JSON 当口令传进来。 */
    private static final int MIN_PASSWORD = 8;
    private static final int MAX_PASSWORD = 64;

    private final SysUserRepository users;
    private final PasswordEncoder encoder;

    public UserService(SysUserRepository users, PasswordEncoder encoder) {
        this.users = Objects.requireNonNull(users, "账号仓储不能为空");
        this.encoder = Objects.requireNonNull(encoder, "口令编码器不能为空");
    }

    public SysUser create(String username, String displayName, String rawPassword,
                          String dept, String city) {
        return users.save(build(username, displayName, rawPassword, dept, city));
    }

    /**
     * 建账号 + 首次授予角色（tasks 4.7.4 / D-41）。
     *
     * <p><b>原子性由仓储的一个方法保证</b>：账号与角色两条语句都落在
     * {@link SysUserRepository#saveWithRoles} 里，事务边界在实现层。此前接口层分两次调用、
     * 各自提交，角色写失败时账号已经落库、角色零行，造出一个违反 REQ-33 的账号
     * （2026-12-03 实测：`zhangsan` 就是这样留下的 id=22 幽灵账号）。
     *
     * <p><b>为什么是 save 而不是 replace</b>：新账号从空集开始授权，没有旧角色要清；
     * 走 replace 会让建号依赖 `sys_user_role` 的 DELETE 权限，而 V2 按 plan 4.1 只授
     * SELECT/INSERT/UPDATE——那正是 P-69 的 `50000`。只有「改已有账号的角色」才需要 replace。
     */
    public SysUser createWithRoles(String username, String displayName, String rawPassword,
                                   String dept, String city, Set<RoleCode> roles) {
        if (roles == null || roles.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "新建账号至少要指定一个角色");
        }
        return users.saveWithRoles(build(username, displayName, rawPassword, dept, city), roles);
    }

    /** 口径校验 + 口令编码只此一处（CK-69 / UK-33）：入参是明文，落库是 BCrypt 串。 */
    private SysUser build(String username, String displayName, String rawPassword,
                          String dept, String city) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "初始口令必填");
        }
        String password = rawPassword.trim();
        if (password.length() < MIN_PASSWORD || password.length() > MAX_PASSWORD) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "初始口令长度需在 %d~%d 之间", MIN_PASSWORD, MAX_PASSWORD);
        }
        try {
            return new SysUser(null, username, displayName, encoder.encode(password), dept, city);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "%s", e.getMessage());
        }
    }

    public List<SysUser> list() {
        return users.findAll();
    }

    /** 账号不存在显式 40401，不返回空对象：调用方要区分「没有这个账号」与「读到了空壳」。 */
    public SysUser findById(long userId) {
        return users.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "账号不存在：%s", userId));
    }

    /**
     * 启用 / 停用账号（`PUT /system/users/{id}/status`）。
     *
     * <p><b>停用才是本系统的「删账号」</b>（{@link SysUser} 类注释）：账号不物理删除，
     * `sys_op_log` 要能指回操作人。停用后登录被 {@code AuthService#login} 以
     * 「账号已停用，请联系管理员」拒绝（P-86：文案按实际原因分档，不再与密码错合并）。
     *
     * <p><b>保护规则不在本类</b>：谁是超级管理员、能不能停自己，是权限与策略问题，
     * 归属接口层（那里才有 {@code AuthContext} 与角色清单）。本类只保证「目标存在」与
     * 「状态真的落到库」——把策略混进来会让同一约束在两处各写一遍。
     */
    public SysUser changeStatus(long userId, boolean enabled) {
        SysUser user = findById(userId);
        if (enabled) {
            user.enable();
        } else {
            user.disable();
        }
        return users.save(user);
    }
}
