package com.njuit.ti.system.interfaces;

import com.njuit.ti.common.enums.DataScope;
import com.njuit.ti.common.enums.RoleClass;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.security.JwtUtils;
import com.njuit.ti.system.application.AuthService;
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
import org.springframework.boot.test.context.TestConfiguration;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * tasks 4.1.1：认证接口（SCN-09、REQ-33、AC-40、plan 6.2）。
 *
 * <p><b>测的是契约，不是算法</b>（plan 10.1）：路由、参数、错误码、鉴权与数据范围。
 * 业务算法（BCrypt 强度、角色折算）由 4.1.2 的实现与后续 Phase 的集成测试承担。
 *
 * <p><b>为什么错误文案要逐字比对</b>：AC-40 之外，tasks 4.1.1 的判据明写「账号不存在与密码
 * 错误返回同一文案与同一 code」。只断言「都是 40001」不够——两个分支若文案不同，
 * 攻击者照样能靠响应体枚举账号，接口测试却全绿。
 *
 * <p><b>为什么 {@code /me} 读 {@code X-User-*} 头而不是再解析一次 Authorization</b>：
 * 5.2.1 的判据要求「服务内不重复验签」，令牌验签由网关（4.1.3）完成并把用户身份注入头；
 * 服务侧只做映射。这里不签真令牌再塞进 Authorization，正是为了把这条边界钉住——
 * 若实现偷偷自己解析令牌，本用例（只给头、不给令牌）会红。
 */
@SpringBootTest(properties = "ti.jwt.secret=" + AuthControllerTest.SECRET)
@AutoConfigureMockMvc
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
    @DisplayName("账号不存在与密码错误：同一 code、同一文案（防用户名枚举）")
    void unknownUserAndWrongPasswordAreIndistinguishable() throws Exception {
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

        assertThat(messageOf(unknownUser)).isEqualTo(messageOf(wrongPassword));
        assertThat(codeOf(unknownUser)).isEqualTo(codeOf(wrongPassword));
    }

    @Test
    @DisplayName("停用账号：与密码错同 code、同文案（否则可枚举出「这个账号存在」）")
    void disabledUserLooksLikeWrongPassword() throws Exception {
        String wrongPassword = mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(TEACHER_USERNAME, "wrong-password")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        String disabled = mockMvc.perform(post("/api/v1/system/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(DISABLED_USERNAME, RAW_PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(messageOf(disabled)).isEqualTo(messageOf(wrongPassword));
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

    private static String loginBody(String username, String password) {
        return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
    }

    private static Integer codeOf(String body) {
        return com.jayway.jsonpath.JsonPath.read(body, "$.code");
    }

    private static String messageOf(String body) {
        return com.jayway.jsonpath.JsonPath.read(body, "$.message");
    }

    /** 只提供端口实现与编码器；{@code AuthService} 由组件扫描创建，测试与生产装配同一份代码。 */
    @TestConfiguration
    static class Fixtures {

        @Bean
        SysUserRepository sysUserRepository() {
            return new InMemorySysUserRepository();
        }

        @Bean
        SysRoleRepository sysRoleRepository() {
            InMemorySysRoleRepository roles = new InMemorySysRoleRepository();
            roles.insert(new SysRole(null, RoleCode.TEACHER, "教师", RoleClass.BUSINESS,
                    DataScope.CAMPUS_DETAIL_OUTSIDE_AGGREGATE));
            roles.insert(new SysRole(null, RoleCode.MAJOR_LEADER, "专业负责人", RoleClass.BUSINESS,
                    DataScope.SCHOOL_AND_REGION));
            roles.insert(new SysRole(null, RoleCode.DATA_ANALYST, "数据分析员", RoleClass.BUSINESS,
                    DataScope.GRANTED));
            // 与 R__seed.sql 同值：数据范围取「全部」，用于验证 BI-07 被破坏时的显式失败
            roles.insert(new SysRole(null, RoleCode.SYS_ADMIN, "系统管理员", RoleClass.SYSTEM,
                    DataScope.ALL));
            return roles;
        }

        @Bean
        PasswordEncoder passwordEncoder() {
            return ENCODER;
        }
    }
}
