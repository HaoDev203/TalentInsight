package com.njuit.ti.system.interfaces;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.security.AuthHeaders;
import com.njuit.ti.common.trace.TraceContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.application.AuthService;
import com.njuit.ti.system.application.AuthService.LoginResult;
import com.njuit.ti.system.application.PasswordChangeService;
import com.njuit.ti.system.interfaces.dto.ChangePasswordRequest;
import com.njuit.ti.system.interfaces.dto.LoginRequest;
import com.njuit.ti.system.interfaces.dto.LoginResponse;
import com.njuit.ti.system.interfaces.dto.MeResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 认证接口（tasks 4.1.2；SCN-09、REQ-33、AC-40、plan 6.2）。
 *
 * <p><b>只做映射，不做业务判断</b>（plan 6.5）：凭据校验与范围折算在 {@link AuthService}，
 * 本类负责 HTTP 入参出参、以及把领域枚举翻成契约里的字符串（角色码走英文常量、
 * 数据范围走 {@code sys_role.data_scope} 的中文值——前端与令牌都用这两个形态）。
 *
 * <p><b>路径前缀是 {@code /system} 而非 {@code /auth}</b>：plan 6.2 的 system 域其余端点
 * （users / perm-requests / op-logs / params）都挂 {@code /api/v1/system}，认证同属 SCN-09，
 * 网关路由也已按服务名划分；单独开一个 {@code /api/v1/auth} 前缀会让「按服务名路由」
 * 多一条例外，而例外从来不只一条。
 *
 * <p><b>{@code /me} 从 {@link AuthHeaders} 读身份，不解析 Authorization</b>：验签归网关（4.1.3），
 * 服务侧重复验签会形成两套「合法令牌」口径（5.2.1 判据）。
 */
@RestController
@RequestMapping("/api/v1/system/auth")
public class AuthController {

    private final AuthService authService;
    private final PasswordChangeService passwordService;

    public AuthController(AuthService authService, PasswordChangeService passwordService) {
        this.authService = authService;
        this.passwordService = passwordService;
    }

    /**
     * 登录。失败码统一 400 / 40001，文案按原因分档（P-86：不存在 / 密码错 / 停用 / 缺字段）。
     */
    @PostMapping("/login")
    public ApiResponse<LoginResponse> login(@Valid @RequestBody(required = false) LoginRequest request) {
        if (request == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, AuthService.CREDENTIALS_REQUIRED);
        }
        LoginResult result = authService.login(request.username(), request.password());
        return ApiResponse.ok(new LoginResponse(
                result.token(),
                codes(result.roles()),
                result.dataScope().code(),
                result.userId()));
    }

    /** 当前会话：角色与数据范围，不回传令牌。 */
    @GetMapping("/me")
    public ApiResponse<MeResponse> me(
            @RequestHeader(name = AuthHeaders.USER_ID, required = false) String userId,
            @RequestHeader(name = AuthHeaders.ROLES, required = false) String roles,
            @RequestHeader(name = AuthHeaders.DATA_SCOPE, required = false) String dataScope) {
        AuthContext context = AuthContext.fromHeaders(userId, roles, dataScope);
        return ApiResponse.ok(new MeResponse(
                context.userId(),
                codes(context.roles()),
                context.dataScope().code()));
    }

    /**
     * 本人改密（REQ-51、AC-76/77、plan 6.2）。
     *
     * <p><b>身份只从 {@link AuthContext} 取</b>：网关注入的 {@code X-User-Id} 是唯一来源，
     * 报文里即便带了 {@code userId} 也无处落脚（{@link ChangePasswordRequest} 没有这个字段）。
     * 少这一个字段，「改别人密码」这条越权路径就不存在——而不是靠实现里记得多判一次。
     *
     * <p><b>为什么不设角色闸门</b>：六类角色都要能改自己的密码（plan 7.4 的 `/profile` 六角色可达）。
     * 这里唯一的前置条件是「有身份」——缺身份头时 {@link AuthContext} 的解析器已抛 {@code 40301}，
     * 请求进不到本方法。
     *
     * <p><b>成功后不回令牌</b>：改密不改变角色与数据范围，签一个新令牌既无必要，
     * 又会让人误以为「旧令牌已被吊销」——本系统没有吊销表（P-99）。
     */
    @PutMapping("/password")
    public ApiResponse<Void> changePassword(AuthContext auth,
                                            @RequestBody(required = false) ChangePasswordRequest request) {
        if (request == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "改密报文不能为空（原密码与新口令必填）");
        }
        passwordService.change(auth.userId(), request.oldPassword(), request.newPassword(),
                TraceContext.current());
        return ApiResponse.ok();
    }

    /** 契约里的角色是英文常量（进 {@code @PreAuthorize} 与前端分支），不写中文名。 */
    private static Set<String> codes(Set<RoleCode> roles) {
        Set<String> codes = new LinkedHashSet<>();
        for (RoleCode role : roles) {
            codes.add(role.code());
        }
        return codes;
    }
}
