package com.njuit.ti.system.application;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.enums.UserStatus;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.JwtUtils;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.domain.SysRole;
import com.njuit.ti.system.domain.SysUser;
import com.njuit.ti.system.domain.repository.SysRoleRepository;
import com.njuit.ti.system.domain.repository.SysUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 登录编排（tasks 4.1.2；SCN-09、REQ-33、AC-40、plan 7.1）。
 *
 * <p>三件事，按顺序：**验身份 → 折算数据范围 → 签发令牌**。角色不在这里发明
 * （来自 {@code sys_user_role}），范围不在这里发明（来自 {@code sys_role.data_scope}），
 * 本类只把仓储里的两份事实接起来——与 3.9.2 的 {@code UserRoleService} 同一纪律。
 *
 * <p><b>失败一律同一文案、同一错误码</b>（40001「用户名或密码错误」）。账号不存在、密码错、
 * 账号停用三种情况对外完全一致：任何可区分的反馈都能被用来枚举学号/工号（AC-40 的防枚举要求）。
 * 账号不存在时也要跑一次 BCrypt 校验（{@link #DUMMY_HASH}），否则「查无此人立即返回」与
 * 「算完哈希再返回」的耗时差本身就是可区分的信号。
 *
 * <p><b>多角色折算取最窄</b>（人类裁决 2026-12-01，P-55）：最小权限原则。业务类三角色可兼任
 * （三员分立只禁跨「三员」类别），而 {@code sys_role.data_scope} 每角色一个值、登录令牌只装单值。
 * 顺序见 {@link #BUSINESS_NARROW_TO_WIDE}；**「授权范围」排在最窄**不是因为它范围小，
 * 而是因为它当前没有可执行的授权载体、可见集为空（P-29 fail-closed）——fail-closed 让兼任者
 * 看到最少数据，而不是把他受授权约束的角色放大成负责人的区域视图。
 *
 * <p><b>三员类与业务类共存是数据被改坏</b>（BI-07 禁止），此时显式失败而不是挑一个：
 * 系统管理员的数据范围若被悄悄折成本校及区域，登录能成功、后续却查不到该管的配置。
 *
 * <p><b>没有签名密钥时服务仍要能启动</b>（4.1.3 落地时实测发现）：{@code ti-common} 只在配置了
 * {@code ti.jwt.secret} 时注册 {@code JwtUtils}（1.1.10 的「七服务可启动」依赖这个条件）。
 * 若本类强制注入该 Bean，未配密钥的环境会**启动即失败**，把已经验收的启动基线打掉。
 * 故改为运行期 fail-closed：凭据校验照旧，签发前若发现无签发器则 {@code 50000} 并说明缺哪个配置。
 * 这与网关对「无密钥」的处理同一条纪律——能启动、但该拒绝的一定拒绝，绝不因为「配不了」而放行。
 */
@Service
public final class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    /** 对外唯一的登录失败文案。改它等于改契约，前端与运维手册都要同步。 */
    public static final String LOGIN_FAILED = "用户名或密码错误";

    /**
     * 账号不存在时用于消耗同等算力的 BCrypt 串（60 位合法格式，非任何真实口令的哈希）。
     * 用常量而不是每次现算：现算会让「查无此人」比「密码错」更慢，反而制造另一种时序差。
     */
    private static final String DUMMY_HASH = "$2a$10$" + "a".repeat(53);

    /**
     * 业务类角色的数据范围「窄 → 宽」序（P-55 裁决，2026-12-01）。
     *
     * <p><b>为什么「授权范围」在最窄</b>：它的可见集不是「小」，而是**当前为空**——plan 7.3 要求
     * 「按授权数据源过滤」，但库中没有授权载体（P-29），`DataScopeResolver` 对该值直接拒绝。
     * 把它排在最前，兼任者取到它之后查业务数据会被拒（fail-closed），而不是被放大成负责人的区域视图。
     *
     * <p>三者之外的取值（全部 / 日志只读）属三员类，BI-07 禁止与业务类共存，故不在此表——
     * 出现即数据被改坏，由 {@link #resolveDataScope} 显式失败。
     */
    private static final List<DataScope> BUSINESS_NARROW_TO_WIDE = List.of(
            DataScope.GRANTED,
            DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE,
            DataScope.SCHOOL_AND_REGION);

    private final SysUserRepository users;
    private final SysRoleRepository roles;

    /**
     * 令牌签发器。{@code ti.jwt.secret} 未配置时 {@code ti-common} 不注册该 Bean，
     * 此处取到 {@code null}——见 {@link #login} 的处理与类注释末段。
     */
    private final JwtUtils jwt;
    private final PasswordEncoder encoder;

    public AuthService(SysUserRepository users, SysRoleRepository roles,
                       ObjectProvider<JwtUtils> jwtProvider, PasswordEncoder encoder) {
        this.users = Objects.requireNonNull(users, "账号仓储不能为空");
        this.roles = Objects.requireNonNull(roles, "角色仓储不能为空");
        this.jwt = jwtProvider.getIfAvailable();
        this.encoder = Objects.requireNonNull(encoder, "密码校验器不能为空");
        if (this.jwt == null) {
            log.warn("未配置 ti.jwt.secret：本服务无法签发令牌，/auth/login 将返回 50000。"
                    + "须与网关共用同一密钥（环境变量 TI_JWT_SECRET），否则两边验签必然不一致。");
        }
    }

    /**
     * 校验凭据并签发访问令牌。
     *
     * @throws BusinessException {@code PARAM_INVALID}：凭据不对（含账号不存在与停用，文案相同）；
     *                           {@code SYSTEM_ERROR}：账号无角色或角色缺失、多角色范围冲突（数据不一致）
     */
    public LoginResult login(String username, String rawPassword) {
        SysUser user = authenticate(username, rawPassword);
        if (user == null || user.status() != UserStatus.ENABLED) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, LOGIN_FAILED);
        }

        Set<RoleCode> held = users.findRoles(user.id());
        if (held.isEmpty()) {
            // 账号未配角色是数据不一致（REQ-33 要求账号至少一个角色），签出去就是一个无角色令牌，
            // 后续所有权限判断都会安静地拒绝——这类问题必须在登录这一步暴露
            throw new BusinessException(ErrorCode.SYSTEM_ERROR,
                    "账号未分配角色，无法签发令牌（REQ-33）：" + user.id());
        }

        DataScope scope = resolveDataScope(held);

        // 放在凭据校验与范围折算之后：凭据错误仍返回统一的 40001，不因运维漏配而改变
        // 认证失败的语义（否则「密码错」与「没配密钥」可区分，又成了账号存在性探针）。
        if (jwt == null) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR,
                    "令牌签名密钥未配置（TI_JWT_SECRET），登录暂不可用");
        }

        String token = jwt.issueAccessToken(user.id(),
                held.stream().map(RoleCode::code).toList(), scope.code());
        return new LoginResult(token, held, scope, user.id());
    }

    /** 校验通过返回账号，否则返回 null（调用方统一按登录失败处理，不区分原因）。 */
    private SysUser authenticate(String username, String rawPassword) {
        if (username == null || username.isBlank() || rawPassword == null || rawPassword.isEmpty()) {
            encoder.matches(rawPassword == null ? "" : rawPassword, DUMMY_HASH);
            return null;
        }
        SysUser user;
        try {
            user = users.findByUsername(username).orElse(null);
        } catch (IllegalArgumentException e) {
            // 登录名归一化对空白串抛 IAE（领域侧 400 语义），此处并入登录失败
            return null;
        }
        String hash = user == null ? DUMMY_HASH : user.passwordHash();
        return encoder.matches(rawPassword, hash) ? user : null;
    }

    /**
     * 角色集 → 单值数据范围（P-55 裁决：多角色取最窄）。
     *
     * <p>单角色直接返回，**不经过排序**——系统管理员（全部）与审计员（日志只读）本就该拿到自己的值，
     * 若把它们塞进「窄→宽」表里，它们会被业务类的顺序挤到别的值上。
     *
     * @throws BusinessException {@code SYSTEM_ERROR}：角色数据缺失，或三员类与业务类共存（违反 BI-07）
     */
    private DataScope resolveDataScope(Set<RoleCode> held) {
        Set<DataScope> scopes = new LinkedHashSet<>();
        for (RoleCode code : held) {
            SysRole role = roles.findByCode(code).orElseThrow(() -> new BusinessException(
                    ErrorCode.SYSTEM_ERROR, "角色数据缺失，无法折算数据范围：" + code.code()));
            scopes.add(role.dataScope());
        }
        if (scopes.size() == 1) {
            return scopes.iterator().next();
        }
        // 先排掉「三员类混进来」：只看 candidate 是否命中会漏掉这种情况——
        // 系统管理员 + 教师 的集合里也含「校内明细+校外聚合」，直接取窄会把管理员悄悄降成教师视图。
        for (DataScope scope : scopes) {
            if (!BUSINESS_NARROW_TO_WIDE.contains(scope)) {
                throw new BusinessException(ErrorCode.SYSTEM_ERROR,
                        "账号同时持有三员类与业务类角色，违反 BI-07，拒绝签发令牌（P-55）：" + scopes);
            }
        }
        for (DataScope candidate : BUSINESS_NARROW_TO_WIDE) {
            if (scopes.contains(candidate)) {
                return candidate;
            }
        }
        throw new BusinessException(ErrorCode.SYSTEM_ERROR, "数据范围折算无匹配项（P-55）：" + scopes);
    }

    /**
     * 登录结果（应用层类型，不引 {@code interfaces.dto}——依赖方向只允许 interfaces → application）。
     *
     * @param token     访问令牌，由 1.2.11 的 {@link JwtUtils} 签发
     * @param roles     账号实际持有的角色（来自仓储，不接受调用方自报）
     * @param dataScope 登录时折算出的单值范围，进令牌 claim，下游不再二次折算（BI-08）
     */
    public record LoginResult(String token, Set<RoleCode> roles, DataScope dataScope, long userId) {
        public LoginResult {
            if (token == null || token.isBlank()) {
                throw new IllegalArgumentException("访问令牌不能为空");
            }
            if (roles == null || roles.isEmpty()) {
                throw new IllegalArgumentException("登录结果至少需要一个角色");
            }
            if (dataScope == null) {
                throw new IllegalArgumentException("数据范围不能为空");
            }
            if (userId <= 0) {
                throw new IllegalArgumentException("用户标识必须为正数");
            }
            roles = Set.copyOf(roles);
        }
    }
}
