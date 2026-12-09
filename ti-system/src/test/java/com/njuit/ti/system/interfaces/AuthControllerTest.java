package com.njuit.ti.system.interfaces;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleClass;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.security.JwtUtils;
import com.njuit.ti.system.application.AuthService;
import com.njuit.ti.system.application.PasswordChangeService;
import com.njuit.ti.system.domain.SysRole;
import com.njuit.ti.system.domain.SysUser;
import com.njuit.ti.system.domain.repository.InMemorySysRoleRepository;
import com.njuit.ti.system.domain.repository.InMemorySysUserRepository;
import com.njuit.ti.system.domain.repository.SysRoleRepository;
import com.njuit.ti.system.domain.repository.SysUserRepository;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.test.context.ActiveProfiles;

/**
 * tasks 4.1.1：认证接口（SCN-09、REQ-33、AC-40、plan 6.2）。
 *
 * <p><b>测的是契约，不是算法</b>（plan 10.1）：路由、参数、错误码、鉴权与数据范围。
 * 业务算法（BCrypt 强度、角色折算）由 4.1.2 的实现与后续 Phase 的集成测试承担。
 *
 * <p><b>为什么错误文案要逐字比对</b>：P-86（2026-12-04 用户裁决）把「账号不存在 / 密码错 / 停用」
 * 从同一文案拆成三种，并**显式推翻**了 4.1.1 原判据「账号不存在与密码错误返回同一文案」。
 * 拆开之后，用例不能再只断言「都是 40001」——那样三种分支文案写成一样也会全绿，
 * 等于把刚推翻的设计又悄悄装回去。故逐个断言文案命中各自常量，并另有一条「停用 + 密码错
 * 先报密码错」，钉住判定顺序（查账号 → 验密码 → 判状态）。
 *
 * <p><b>为什么 {@code /me} 读 {@code X-User-*} 头而不是再解析一次 Authorization</b>：
 * 5.2.1 的判据要求「服务内不重复验签」，令牌验签由网关（4.1.3）完成并把用户身份注入头；
 * 服务侧只做映射。这里不签真令牌再塞进 Authorization，正是为了把这条边界钉住——
 * 若实现偷偷自己解析令牌，本用例（只给头、不给令牌）会红。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = "ti.jwt.secret=" + AuthControllerTest.SECRET)
@AutoConfigureMockMvc
@Import(SystemTestFixtures.class)
@DisplayName("4.1.1 认证接口（REQ-33 · AC-40）")
class AuthControllerTest {

    /** HS256 至少 256 位；测试用固定密钥，避免每次启动重新生成导致令牌不可复算。 */
    static final String SECRET = "talentinsight-test-secret-key-0123456789abcdef";

    private static final String RAW_PASSWORD = "Passw0rd!";
    private static final String TEACHER_USERNAME = "teacher01";
    private static final String DISABLED_USERNAME = "disabled01";
    private static final String MULTI_BIZ_USERNAME = "multibiz01";
    private static final String MULTI_GRANTED_USERNAME = "multigrant01";
    private static final String BROKEN_SOD_USERNAME = "brokensod01";

    /**
     * 改密用例的专用账号。
     *
     * <p>**不复用 `teacher01`**：{@code @SpringBootTest} 的上下文在同一个类里只起一次，
     * 内存仓储是单例——改密用例把 `teacher01` 的口令改掉后，其余登录用例会集体变红，
     * 而报错是「登录返回 40001」，看起来像登录坏了。专用账号 + 每个用例先把口令复位，
     * 才能既验「旧口令失效」又不污染邻居。
     */
    private static final String PWD_USERNAME = "pwd01";

    private static final PasswordEncoder ENCODER = new BCryptPasswordEncoder();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtUtils jwtUtils;

    @Autowired
    private SysUserRepository users;

    @BeforeEach
    void seedOnce() {
        // 每个用例都从同一份固定夹具出发：登录不应改写账号状态（记录登录时间属审计，不在 4.1.1）
        if (users.findByUsername(TEACHER_USERNAME).isPresent()) {
            resetPasswordAccount();
            return;
        }
        SysUser teacher = users.save(new SysUser(null, TEACHER_USERNAME, "张老师",
                ENCODER.encode(RAW_PASSWORD), "计算机学院", "南京"));
        users.replaceRoles(teacher.id(), Set.of(RoleCode.TEACHER));

        SysUser disabled = users.save(new SysUser(null, DISABLED_USERNAME, "已停用",
                ENCODER.encode(RAW_PASSWORD), "计算机学院", "南京"));
        disabled.disable();
        users.save(disabled);
        users.replaceRoles(disabled.id(), Set.of(RoleCode.TEACHER));

        // 多角色夹具（P-55 裁决：取最窄）
        SysUser multiBiz = users.save(new SysUser(null, MULTI_BIZ_USERNAME, "教师兼负责人",
                ENCODER.encode(RAW_PASSWORD), "计算机学院", "南京"));
        users.replaceRoles(multiBiz.id(), Set.of(RoleCode.TEACHER, RoleCode.MAJOR_LEADER));

        SysUser multiGranted = users.save(new SysUser(null, MULTI_GRANTED_USERNAME, "负责人兼分析员",
                ENCODER.encode(RAW_PASSWORD), "计算机学院", "南京"));
        users.replaceRoles(multiGranted.id(), Set.of(RoleCode.MAJOR_LEADER, RoleCode.DATA_ANALYST));

        // 三员类 + 业务类共存：BI-07 禁止，属数据被改坏
        SysUser brokenSod = users.save(new SysUser(null, BROKEN_SOD_USERNAME, "越界账号",
                ENCODER.encode(RAW_PASSWORD), "计算机学院", "南京"));
        users.replaceRoles(brokenSod.id(), Set.of(RoleCode.SYS_ADMIN, RoleCode.TEACHER));

        SysUser pwd = users.save(new SysUser(null, PWD_USERNAME, "改密账号",
                ENCODER.encode(RAW_PASSWORD), "计算机学院", "南京"));
        users.replaceRoles(pwd.id(), Set.of(RoleCode.TEACHER));
    }

    /**
     * 把改密专用账号的口令与状态复位。
     *
     * <p>不复位就会出现「单独跑绿、全类跑红」：上一个用例已经把口令改成新值，
     * 下一个用例拿 `RAW_PASSWORD` 登录自然 40001。复位必须每个用例都做，
     * 不能只在建号时做一次。
     */
    private void resetPasswordAccount() {
        SysUser pwd = users.findByUsername(PWD_USERNAME).orElse(null);
        if (pwd == null) {
            SysUser created = users.save(new SysUser(null, PWD_USERNAME, "改密账号",
                    ENCODER.encode(RAW_PASSWORD), "计算机学院", "南京"));
            users.replaceRoles(created.id(), Set.of(RoleCode.TEACHER));
            return;
        }
        pwd.changePassword(ENCODER.encode(RAW_PASSWORD));
        if (pwd.status() != com.njuit.ti.common.enums.UserStatus.ENABLED) {
            pwd.enable();
        }
        users.save(pwd);
        if (users.findRoles(pwd.id()).isEmpty()) {
            users.replaceRoles(pwd.id(), Set.of(RoleCode.TEACHER));
        }
    }

    @Test
    @DisplayName("登录成功：返回令牌、角色与数据范围（AC-40）")
    void loginReturnsTokenRolesAndDataScope() throws Exception {
        mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(TEACHER_USERNAME, RAW_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.roles[0]").value("TEACHER"))
                .andExpect(jsonPath("$.data.dataScope").value(DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE.code()))
                // 1.2.8 的全局约定：Long 一律序列化为字符串（JS 安全整数 2^53-1，雪花 ID 按数字下发会丢精度）
                .andExpect(jsonPath("$.data.userId").value("1"));
    }

    @Test
    @DisplayName("令牌由 1.2.11 签发：解析回同一用户、角色与范围")
    void loginTokenCarriesIdentity() throws Exception {
        String body = mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(TEACHER_USERNAME, RAW_PASSWORD)))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        String token = com.jayway.jsonpath.JsonPath.read(body, "$.data.token");
        Claims claims = jwtUtils.parse(token);

        assertThat(jwtUtils.isAccessToken(claims)).isTrue();
        assertThat(claims.get(JwtUtils.CLAIM_USER_ID, String.class)).isNotBlank();
        assertThat(claims.get(JwtUtils.CLAIM_ROLES, java.util.List.class)).containsExactly("TEACHER");
        assertThat(claims.get(JwtUtils.CLAIM_DATA_SCOPE, String.class))
                .isEqualTo(DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE.code());
    }

    @Test
    @DisplayName("密码错误：400 + 40001")
    void wrongPasswordIsParamInvalid() throws Exception {
        mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(TEACHER_USERNAME, "wrong-password")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("账号不存在与密码错误：同 code、不同文案（P-86 推翻 4.1 的同文案防枚举）")
    void unknownUserAndWrongPasswordHaveDistinctMessages() throws Exception {
        String wrongPassword = mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(TEACHER_USERNAME, "wrong-password")))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        String unknownUser = mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("no-such-user", "wrong-password")))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(codeOf(unknownUser)).isEqualTo(codeOf(wrongPassword));
        assertThat(messageOf(unknownUser)).isEqualTo(AuthService.ACCOUNT_NOT_FOUND);
        assertThat(messageOf(wrongPassword)).isEqualTo(AuthService.PASSWORD_WRONG);
    }

    @Test
    @DisplayName("停用账号：40001 + 「账号已停用，请联系管理员」（P-86）")
    void disabledUserIsToldDisabled() throws Exception {
        mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(DISABLED_USERNAME, RAW_PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(AuthService.ACCOUNT_DISABLED));
    }

    @Test
    @DisplayName("停用账号 + 密码错：先报密码错，不让「账号存在」免费得到（P-86）")
    void disabledUserWithWrongPasswordReportsPasswordFirst() throws Exception {
        mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(DISABLED_USERNAME, "wrong-password")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(AuthService.PASSWORD_WRONG));
    }

    @Test
    @DisplayName("空报文体：40001 + 提示补齐，不报「账号不存在」")
    void emptyBodyAsksForCredentials() throws Exception {
        mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(AuthService.CREDENTIALS_REQUIRED));
    }

    @Test
    @DisplayName("登录名按 UK-33 归一：大小写与首尾空白不影响登录")
    void usernameIsNormalizedBeforeLookup() throws Exception {
        mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("  Teacher01 ", RAW_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    @DisplayName("多业务角色取最窄（P-55）：教师+负责人 → 校内明细+校外聚合，不是负责人的区域视图")
    void multiBusinessRoleTakesNarrowest() throws Exception {
        mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(MULTI_BIZ_USERNAME, RAW_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dataScope")
                        .value(DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE.code()));
    }

    @Test
    @DisplayName("含「授权范围」的多角色取最窄=fail-closed（P-55、P-29），不放大成区域视图")
    void multiRoleWithGrantedIsFailClosed() throws Exception {
        mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(MULTI_GRANTED_USERNAME, RAW_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dataScope").value(DataScope.GRANTED.code()));
    }

    @Test
    @DisplayName("三员类与业务类共存：拒绝签发（BI-07），不把管理员降成教师视图")
    void separationOfDutiesViolationIsRejected() throws Exception {
        mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(BROKEN_SOD_USERNAME, RAW_PASSWORD)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(50000));
    }

    @Test
    @DisplayName("/me：返回角色与数据范围，不返回令牌")
    void meReturnsRolesAndDataScope() throws Exception {
        mockMvc.perform(get("/api/v1/system/auth/me")
                        .header("X-User-Id", "1")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE.name()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value("1"))
                .andExpect(jsonPath("$.data.roles[0]").value("TEACHER"))
                .andExpect(jsonPath("$.data.dataScope").value(DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE.code()))
                .andExpect(jsonPath("$.data.token").doesNotExist());
    }

    @Test
    @DisplayName("/me 缺身份头：403 + 40301（P-32 六码内无 401）")
    void meWithoutIdentityHeadersIsForbidden() throws Exception {
        mockMvc.perform(get("/api/v1/system/auth/me"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    @Test
    @DisplayName("/me 带未知角色：403 + 40301，不降级为匿名")
    void meWithUnknownRoleIsForbidden() throws Exception {
        mockMvc.perform(get("/api/v1/system/auth/me")
                        .header("X-User-Id", "1")
                        .header("X-User-Roles", "NOT_A_ROLE")
                        .header("X-User-Data-Scope", DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE.name()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    @Test
    @DisplayName("改密成功：新口令可登录，原口令随即被拒（AC-76）")
    void changePasswordRotatesCredential() throws Exception {
        String newPassword = "NewPassw0rd!";

        mockMvc.perform(put("/api/v1/system/auth/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-User-Id", String.valueOf(pwdUserId()))
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE.name())
                        .content(changeBody(RAW_PASSWORD, newPassword)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(PWD_USERNAME, newPassword)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(PWD_USERNAME, RAW_PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(AuthService.PASSWORD_WRONG));
    }

    @Test
    @DisplayName("原口令错：40001 + 「原密码错误」，且原口令仍可登录（AC-77 ①）")
    void changePasswordWithWrongOldPasswordChangesNothing() throws Exception {
        mockMvc.perform(put("/api/v1/system/auth/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-User-Id", String.valueOf(pwdUserId()))
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE.name())
                        .content(changeBody("not-my-password", "NewPassw0rd!")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(PasswordChangeService.OLD_PASSWORD_WRONG));

        mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(PWD_USERNAME, RAW_PASSWORD)))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("新口令不合规：40001 + 长度区间，不改库（AC-77 ②）")
    void changePasswordWithShortCredentialIsRejected() throws Exception {
        mockMvc.perform(put("/api/v1/system/auth/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-User-Id", String.valueOf(pwdUserId()))
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE.name())
                        .content(changeBody(RAW_PASSWORD, "1234567")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("8~64")));
    }

    @Test
    @DisplayName("缺身份头：403 + 40301，改不了任何人的密码")
    void changePasswordWithoutIdentityIsForbidden() throws Exception {
        mockMvc.perform(put("/api/v1/system/auth/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(changeBody(RAW_PASSWORD, "NewPassw0rd!")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    /**
     * 报文里塞一个**别人的** `userId`：改的仍是自己那行。
     *
     * <p>断言「改对了」而不是「报错了」——本接口刻意忽略未知字段（而非校验后拒绝）：
     * 客户端多带一个字段不该失败，但更不能生效。若实现改成从报文取 id，
     * 这条用例会红在「另一个账号的口令被改了」上，而不仅是一个 400。
     */
    @Test
    @DisplayName("报文里的 userId 被忽略：改的是令牌身份对应那行（REQ-51）")
    void userIdInBodyIsIgnored() throws Exception {
        SysUser teacher = users.findByUsername(TEACHER_USERNAME).orElseThrow();
        String teacherHashBefore = teacher.passwordHash();

        mockMvc.perform(put("/api/v1/system/auth/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-User-Id", String.valueOf(pwdUserId()))
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE.name())
                        .content("{\"userId\":\"" + teacher.id() + "\",\"oldPassword\":\""
                                + RAW_PASSWORD + "\",\"newPassword\":\"NewPassw0rd!\"}"))
                .andExpect(status().isOk());

        assertThat(users.findByUsername(TEACHER_USERNAME).orElseThrow().passwordHash())
                .isEqualTo(teacherHashBefore);
        assertThat(ENCODER.matches("NewPassw0rd!",
                users.findByUsername(PWD_USERNAME).orElseThrow().passwordHash())).isTrue();
    }

    private long pwdUserId() {
        return users.findByUsername(PWD_USERNAME).orElseThrow().id();
    }

    private static String changeBody(String oldPassword, String newPassword) {
        return "{\"oldPassword\":\"" + oldPassword + "\",\"newPassword\":\"" + newPassword + "\"}";
    }

    private static String loginBody(String username, String password) {
        return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
    }

    private static Integer codeOf(String body) {
        return com.jayway.jsonpath.JsonPath.read(body, "$.code");
    }

    private static String messageOf(String body) {
        return com.jayway.jsonpath.JsonPath.read(body, "$.message");
    }
}
