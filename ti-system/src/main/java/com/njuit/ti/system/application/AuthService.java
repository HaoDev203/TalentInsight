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
 * <p><b>失败文案按实际原因分档</b>（P-86 裁决，2026-12-04，推翻 4.1 的「同文案」）：
 * 账号不存在 → {@link #ACCOUNT_NOT_FOUND}；密码错 → {@link #PASSWORD_WRONG}；
 * 账号停用 → {@link #ACCOUNT_DISABLED}。错误码统一 {@code 40001}——三种都是「这次凭据不成立」，
 * 归参数类失败，不新增码。
 *
 * <p><b>为什么推翻 4.1 的防枚举设计</b>：4.1 的原判断是「三种情况同文案 + 账号不存在时跑
 * {@code DUMMY_HASH}」，目的是不让攻击者靠文案枚举账号。但 AC-40 原文只写权限与数据范围，
 * 防枚举是实现判断而非需求。本系统账号是校内工号/学号、不开放注册，枚举收益低；
 * 而停用后只看到「用户名或密码错误」会被误读成「密码被改了」，运维与演示成本更高。
 * **代价已登记**：文案拆分后即可判断某学号是否存在；{@code DUMMY_HASH} 的时序掩护随之失效并已删除，
 * 留着只会让后来者以为仍在防枚举。要恢复防枚举须整体回退本条，不是加开关。
 *
 * <p><b>判定顺序是「查账号 → 验密码 → 判状态」</b>：停用账号输错密码时先报「密码错误」，
 * 不让「知道这个账号存在」变成免费信息。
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

    /** 账号不存在。与密码错分开，便于用户判断是「账号输错」还是「密码输错」（P-86）。 */
    public static final String ACCOUNT_NOT_FOUND = "账号不存在";

    /** 密码错。 */
    public static final String PASSWORD_WRONG = "密码错误";

    /** 账号已停用。管理员停用后登录必须看懂原因，否则会误判成密码被改（P-86）。 */
    public static final String ACCOUNT_DISABLED = "账号已停用，请联系管理员";

    /** 用户名或密码为空：请求不完整，提示补齐，不与「凭据不对」混为一谈。 */
    public static final String CREDENTIALS_REQUIRED = "账号和密码不能为空";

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
     * @throws BusinessException {@code PARAM_INVALID}：账号不存在 / 密码错 / 账号停用 / 凭据为空
     *                           （四种文案不同，错误码相同——P-86）；
     *                           {@code SYSTEM_ERROR}：账号无角色或角色缺失、多角色范围冲突（数据不一致）
     */
    public LoginResult login(String username, String rawPassword) {
        SysUser user = authenticate(username, rawPassword);
        if (user.status() != UserStatus.ENABLED) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, ACCOUNT_DISABLED);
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

    /**
     * 校验账号与密码，返回通过凭据校验的账号（状态另判）。
     *
     * <p>三种失败各有自己的文案（P-86），所以这里不返回 {@code null} 让调用方去猜原因——
     * 「查不到」与「密码不对」在同一处抛出，才不会有人把两者又合并回去。
     */
    private SysUser authenticate(String username, String rawPassword) {
        if (username == null || username.isBlank() || rawPassword == null || rawPassword.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, CREDENTIALS_REQUIRED);
        }
        SysUser user;
        try {
            user = users.findByUsername(username).orElse(null);
        } catch (IllegalArgumentException e) {
            // 登录名归一化对空白串抛 IAE（领域侧 400 语义），此处按「查无此账号」处理
            throw new BusinessException(ErrorCode.PARAM_INVALID, ACCOUNT_NOT_FOUND);
        }
        if (user == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, ACCOUNT_NOT_FOUND);
        }
        if (!encoder.matches(rawPassword, user.passwordHash())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, PASSWORD_WRONG);
        }
        return user;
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
