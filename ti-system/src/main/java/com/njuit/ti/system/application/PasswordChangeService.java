package com.njuit.ti.system.application;

import com.njuit.ti.common.enums.LogResult;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.domain.PasswordPolicy;
import com.njuit.ti.system.domain.SysUser;
import com.njuit.ti.system.domain.repository.SysUserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/**
 * 本人改密（spec REQ-51、AC-76/77；tasks 3.9.12；plan 6.2、7.4）。
 *
 * <p><b>为什么不放进 {@link AuthService}。</b>那个类回答的是「这次登录成不成立」——
 * 凭据校验、数据范围折算、签发令牌三件事，缺任何一件登录都不成立。改密与登录无关：
 * 它不签令牌、不读角色、也不改变数据范围，唯一的交集是「都要比对一次 BCrypt」。
 * 合成一个类之后，任何一次登录链路的调整都会牵动改密（反之亦然），
 * 而两者的验收判据完全不同（AC-40 对 AC-76/77）。
 *
 * <p><b>顺序写死为「查账号 → 验原密码 → 验新口令强度 → 编码 → 一次落库」。</b>
 * 关键是**校验全部在 {@code changePassword} 之前**：{@code SysUser} 是可变对象，
 * 一旦先改了再校验，失败时内存里已经是新散列——内存仓储甚至会把这份「失败的结果」返回给
 * 后续断言（{@code findById} 返回同一实例）。AC-77 要求「口令未被修改」，可验的形态就是
 * 「失败时 {@code save} 零次调用」。
 *
 * <p><b>本类是 {@code public class} 而不是项目里常见的 {@code public final class}。</b>
 * 方法带 {@code @Transactional}，Spring 用 CGLIB 生成子类来织入事务；类一旦声明 final，
 * 代理生成即失败、**服务启动就挂**（v4.96 的 `CourseService` 真实踩过，单测看不见——
 * 测试直接用内存替身 {@code new} 出来，根本没走代理）。这条注释就是防止有人「统一风格」
 * 把 final 加回来。
 *
 * <p><b>只记成功，不记失败。</b>失败的三条路径（原密码错、新口令过短、新口令为空）都是
 * 参数问题，会原样回给调用方，调用方不会误以为改成了；而把它们写进 {@code sys_op_log}
 * 只会让审计表被误操作灌满，真正要查的「谁改了密码」反而被埋掉。登录失败另有专门链路
 * （{@code OpLogService.logLogin}，NFR-10 要求失败也记），两者的取舍不同：**登录失败是
 * 攻击信号，改密失败通常是手滑**。
 *
 * <p><b>不吊销令牌</b>：令牌是无状态 JWT，服务端没有吊销表（登记 P-99）。改密成功后，
 * 已签发的旧令牌在其有效期内仍可使用；「原密码登录被拒」是登录通道的事实，页面另行
 * 清本地会话并跳登录。在这里假装吊销（比如返回一个「已登出所有设备」的字段）就是撒谎。
 */
@Service
public class PasswordChangeService {

    /** 原密码为空：请求不完整，与「原密码不对」分开说，否则用户会反复试同一个空串。 */
    public static final String OLD_PASSWORD_REQUIRED = "原密码必填";

    /** 原密码不符。与登录的「密码错误」分开措辞：改密页面上说的是「原密码」这一栏。 */
    public static final String OLD_PASSWORD_WRONG = "原密码错误";

    /** 审计留痕的业务类型，与 `sys_op_log.biz_type` 的既有取值风格一致（如 `sys_param`）。 */
    static final String BIZ_TYPE = "sys_user";

    /** 审计动作名。写动作而不是「UPDATE」，审计员读日志时看的是业务语义。 */
    static final String ACTION = "修改密码";

    private final SysUserRepository users;
    private final PasswordEncoder encoder;
    private final OpLogService opLog;

    public PasswordChangeService(SysUserRepository users, PasswordEncoder encoder, OpLogService opLog) {
        this.users = Objects.requireNonNull(users, "账号仓储不能为空");
        this.encoder = Objects.requireNonNull(encoder, "口令编码器不能为空");
        this.opLog = Objects.requireNonNull(opLog, "操作日志不能为空");
    }

    /**
     * 修改本人密码。
     *
     * @param userId      当前用户标识，只从网关注入的身份头来（**不接受请求体里的 id**）
     * @param oldPassword 原密码明文，仅用于与库内散列比对，不落库、不记日志
     * @param newPassword 新密码明文，按 {@link PasswordPolicy} 校验后编码
     * @param traceId     链路号，仅用于把审计行与请求日志串起来；可为 {@code null}
     * @throws BusinessException {@code 40401} 账号不存在（令牌指向已删账号）；
     *                           {@code 40001} 原密码为空 / 不符 / 新口令不合规
     */
    @Transactional
    public void change(long userId, String oldPassword, String newPassword, String traceId) {
        SysUser user = users.findById(userId).orElseThrow(() -> new BusinessException(
                ErrorCode.NOT_FOUND, "账号不存在：%s", userId));

        if (oldPassword == null || oldPassword.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, OLD_PASSWORD_REQUIRED);
        }
        // 与登录同一个比对器：两处若用不同强度参数，改完密可能登不进去
        if (!encoder.matches(oldPassword, user.passwordHash())) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, OLD_PASSWORD_WRONG);
        }

        String plain = requirePolicy(newPassword);
        // 到这一步才开始改动内存对象：前面任何一次抛出，user 都还是库里的原样
        user.changePassword(encoder.encode(plain));
        users.save(user);

        opLog.logOperation(userId, user.username(), BIZ_TYPE, String.valueOf(userId), ACTION,
                detail(), traceId, LogResult.SUCCESS);
    }

    /** 领域侧抛 {@code IllegalArgumentException}，在这里翻成 `40001`（与 `UserService` 同一纪律）。 */
    private static String requirePolicy(String newPassword) {
        try {
            return PasswordPolicy.require(newPassword, "新口令");
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "%s", e.getMessage());
        }
    }

    /**
     * 审计明细：只说「哪个字段变了、什么时候」，**不写口令、也不写散列**。
     *
     * <p>把散列写进审计表，等于把口令库（可离线爆破的那一份）复制到一个只许增不许删的地方——
     * 审计表要留存 6 个月（NFR-10），泄一次就是永久泄漏。
     */
    private static String detail() {
        return "{\"field\":\"password_hash\",\"change\":\"已变更\",\"pwdUpdatedAt\":\""
                + java.time.LocalDateTime.now() + "\"}";
    }
}
