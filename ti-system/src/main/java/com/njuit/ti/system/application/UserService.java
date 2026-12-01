package com.njuit.ti.system.application;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.domain.SysUser;
import com.njuit.ti.system.domain.repository.SysUserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Objects;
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
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "初始口令必填");
        }
        String password = rawPassword.trim();
        if (password.length() < MIN_PASSWORD || password.length() > MAX_PASSWORD) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "初始口令长度需在 %d~%d 之间", MIN_PASSWORD, MAX_PASSWORD);
        }
        try {
            return users.save(new SysUser(null, username, displayName, encoder.encode(password),
                    dept, city));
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
}
