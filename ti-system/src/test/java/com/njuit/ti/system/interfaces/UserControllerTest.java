package com.njuit.ti.system.interfaces;

import com.njuit.ti.system.domain.repository.InMemorySysUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.test.context.ActiveProfiles;

/**
 * tasks 4.7.1 / 4.7.2：账号与角色的维护接口（SCN-09、REQ-33/34、AC-40/AC-41）。
 *
 * <p>三条判据的落点：
 * <ol>
 *   <li><b>冲突授权返回 40901 且响应含违反的约束名</b>——只断言状态码不够：把 40901 换成
 *       「保存失败」这种笼统文案，管理员永远不知道自己踩了哪条分立约束（AC-41 要求可定位）；</li>
 *   <li><b>角色分配走 3.9.1</b>——替换是**全量**的（授权界面「勾完提交」），增量语义下漏传一项
 *       等于「不取消」，权限只增不减；</li>
 *   <li><b>冲突校验走 2.4.18</b>——先校验、后落库。反过来的话被拒时已经留下半个授权，
 *       「刚才那个 409 到底改没改」是最难查的一类问题。</li>
 * </ol>
 *
 * <p>另加两条必须有的：响应里**没有 `passwordHash`**（进了响应体就等于发给浏览器与代理日志，
 * 而它足以离线爆破）；未知角色码 `40001` 并回显原值。角色码**大小写不敏感**（`teacher` 归一到
 * `TEACHER`，属容错而非放宽），但拼错成 `ROOT` 这类不存在的码必须显式拒——静默忽略会变成
 * 「保存成功但没生效」，界面上看不出任何异常。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(SystemTestFixtures.class)
@DisplayName("4.7.1/4.7.2 账号与角色（REQ-33/34 · AC-40/41）")
class UserControllerTest {

    private static final String ADMIN_ID = "1";
    private static final String ADMIN_ROLES = "SYS_ADMIN";
    private static final String ADMIN_SCOPE = "ALL";

    /**
     * 启停用例的操作者 id 单独取 100：内置仓储的自增从 1 开始，若沿用 {@link #ADMIN_ID}
     * 就会让「目标 id == 操作者 id」误触发自我停用保护，测到的不是被测规则。
     */
    private static final String CALLER_ID = "100";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemorySysUserRepository users;

    @BeforeEach
    void reset() {
        // 只清账号：六个角色由测试装配一次性播种（与 R__seed.sql 同值），本类不改角色本身
        users.clear();
    }

    @Test
    @DisplayName("账号：新建后可在列表回读，响应不含口令哈希")
    void createsAndListsUser() throws Exception {
        mockMvc.perform(post("/api/v1/system/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"Teacher01","displayName":"张老师","password":"Passw0rd!",
                                 "dept":"软件学院","city":"南京","roles":["TEACHER"]}
                                """)
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value("1"));

        mockMvc.perform(get("/api/v1/system/users?page=1&size=10")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                // 登录名归一为小写（UK-33 的领域侧前提）
                .andExpect(jsonPath("$.data.list[0].username").value("teacher01"))
                .andExpect(jsonPath("$.data.list[0].roles[0]").value("TEACHER"))
                .andExpect(jsonPath("$.data.list[0].status").value("启用"))
                .andExpect(jsonPath("$.data.list[0].passwordHash").doesNotExist());
    }

    @Test
    @DisplayName("账号：重名 40901；未知角色码 40001 并回显")
    void rejectsDuplicateUsernameAndUnknownRole() throws Exception {
        createUser("teacher01", "TEACHER");

        mockMvc.perform(post("/api/v1/system/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"teacher01","displayName":"另一个","password":"Passw0rd!",
                                 "roles":["TEACHER"]}
                                """)
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40901));

        mockMvc.perform(post("/api/v1/system/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"teacher02","displayName":"李老师","password":"Passw0rd!",
                                 "roles":["ROOT"]}
                                """)
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("ROOT")));
    }

    @Test
    @DisplayName("角色分配：全量替换后回读（旧角色被取消，不是只做并集）")
    void assignRolesReplacesWholeSet() throws Exception {
        long userId = createUser("teacher01", "TEACHER");

        mockMvc.perform(put("/api/v1/system/users/" + userId + "/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"TEACHER\",\"MAJOR_LEADER\"]}")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/system/users")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(jsonPath("$.data.list[0].roles.length()").value(2));

        // 再换成一个：全量替换语义下前两个都被取消
        mockMvc.perform(put("/api/v1/system/users/" + userId + "/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"DATA_ANALYST\"]}")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/system/users")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(jsonPath("$.data.list[0].roles.length()").value(1))
                .andExpect(jsonPath("$.data.list[0].roles[0]").value("DATA_ANALYST"));
    }

    @Test
    @DisplayName("冲突授权：系统管理员与审计员跨类持有 40901，且响应含违反的约束名")
    void rejectsConflictGrant() throws Exception {
        long userId = createUser("teacher01", "TEACHER");

        mockMvc.perform(put("/api/v1/system/users/" + userId + "/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        // v3.22 删「安全管理员」后，可构造的两两组合只剩 SYS × AUDIT = SOF-HOLD-02
                        .content("{\"roles\":[\"SYS_ADMIN\",\"AUDITOR\"]}")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40901))
                // 约束码进文案：管理员据此知道踩了哪条分立规则（AC-41）
                .andExpect(jsonPath("$.message").value(containsString("SOF-HOLD-02")));

        // 被拒时不留半个授权：角色仍是原来那一个
        mockMvc.perform(get("/api/v1/system/users")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(jsonPath("$.data.list[0].roles.length()").value(1))
                .andExpect(jsonPath("$.data.list[0].roles[0]").value("TEACHER"));
    }

    @Test
    @DisplayName("角色分配：空 roles 40001（账号至少一个角色，REQ-33）")
    void rejectsEmptyRoles() throws Exception {
        long userId = createUser("teacher01", "TEACHER");

        mockMvc.perform(put("/api/v1/system/users/" + userId + "/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[]}")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("角色清单：六角色齐备，含类别与数据范围")
    void listsSixRoles() throws Exception {
        mockMvc.perform(get("/api/v1/system/roles")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(5))
                // 插入顺序即枚举声明顺序（v3.22 删 SEC_ADMIN）：SYS_ADMIN / AUDITOR / …
                .andExpect(jsonPath("$.data[0].code").value("SYS_ADMIN"))
                .andExpect(jsonPath("$.data[0].dataScope").value("全部"))
                .andExpect(jsonPath("$.data[1].code").value("AUDITOR"))
                .andExpect(jsonPath("$.data[1].roleClass").value("审计"));
    }

    @Test
    @DisplayName("权限：非系统管理员一律 40301（矩阵该行只给系统管理员 ●）")
    void enforcesAdminOnly() throws Exception {
        long userId = createUser("teacher01", "TEACHER");

        for (String[] other : new String[][]{
                {"7", "DATA_ANALYST", "GRANTED"},
                {"9", "TEACHER", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"}}) {
            mockMvc.perform(get("/api/v1/system/users")
                            .header("X-User-Id", other[0])
                            .header("X-User-Roles", other[1])
                            .header("X-User-Data-Scope", other[2]))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(40301));
        }

        mockMvc.perform(put("/api/v1/system/users/" + userId + "/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"SYS_ADMIN\"]}")
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    @Test
    @DisplayName("校验：必填字段为空 40001，message 为中文（不是 Bean Validation 默认英文）")
    void rejectsBlankFieldsWithChineseMessage() throws Exception {
        mockMvc.perform(post("/api/v1/system/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\",\"displayName\":\"\",\"password\":\"\",\"roles\":[\"TEACHER\"]}")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("参数校验失败")))
                // 字段名同时进 data[]：message 给监控/支持，data[] 给表单组件定位
                .andExpect(jsonPath("$.data[0].field").value(notNullValue()));
    }

    @Test
    @DisplayName("口令越界（<8 位）同样 40001，且逐字段文案是中文而非 Bean Validation 默认英文")
    void rejectsOutOfRangePasswordWithChineseReason() throws Exception {
        mockMvc.perform(post("/api/v1/system/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"tt05\",\"displayName\":\"王老师\",\"password\":\"abc\",\"roles\":[\"TEACHER\"]}")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("参数校验失败")))
                // 断言自定义中文文案本身，防止有人把 message 删掉退化成 "size must be between 8 and 64"
                .andExpect(jsonPath("$.data[0].message").value(containsString("口令长度需在 8~64 之间")));
    }

    @Test
    @DisplayName("账号：角色为空 40001 且不落库（P-69 的「半个账号」不可复现）")
    void rejectsEmptyRolesWithoutPersisting() throws Exception {
        mockMvc.perform(post("/api/v1/system/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"norole\",\"displayName\":\"无角色\",\"password\":\"Passw0rd!\",\"roles\":[]}")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        // 关键断言不是状态码而是「没有残留」：账号写入与授权若仍是两次调用，
        // 校验失败会留下一个 id 存在、角色零行的账号（2026-12-03 实测的 id=22）
        assertThat(users.findAll()).as("被拒时不得留下任何账号").isEmpty();
    }

    @Test
    @DisplayName("启停：停用后列表状态为「停用」，再次启用可恢复")
    void disablesAndReEnablesUser() throws Exception {
        long userId = createUser("teacher01", "TEACHER");

        mockMvc.perform(put("/api/v1/system/users/" + userId + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}")
                        .header("X-User-Id", CALLER_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isOk())
                // 回执直接带新状态：调用方不必再拉一次列表才知道成没成
                .andExpect(jsonPath("$.data.status").value("停用"));

        mockMvc.perform(get("/api/v1/system/users")
                        .header("X-User-Id", CALLER_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(jsonPath("$.data.list[0].status").value("停用"));

        mockMvc.perform(put("/api/v1/system/users/" + userId + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}")
                        .header("X-User-Id", CALLER_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("启用"));
    }

    @Test
    @DisplayName("启停：系统管理员（超管）不可停用，且状态不被改动")
    void refusesDisablingSuperAdmin() throws Exception {
        long adminId = createUser("another_admin", "SYS_ADMIN");

        mockMvc.perform(put("/api/v1/system/users/" + adminId + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}")
                        .header("X-User-Id", CALLER_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("超级管理员")));

        // 被拒时不得留下「已停用」：这是「没有超管能再登进来」的唯一防线
        mockMvc.perform(get("/api/v1/system/users")
                        .header("X-User-Id", CALLER_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(jsonPath("$.data.list[0].status").value("启用"));
    }

    @Test
    @DisplayName("启停：不能停用当前登录账号")
    void refusesDisablingSelf() throws Exception {
        mockMvc.perform(put("/api/v1/system/users/" + CALLER_ID + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}")
                        .header("X-User-Id", CALLER_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("当前登录")));
    }

    @Test
    @DisplayName("启停：非系统管理员 40301；缺 enabled 40001；账号不存在 40401")
    void rejectsStatusChangeForWrongCallerOrBadRequest() throws Exception {
        long userId = createUser("teacher01", "TEACHER");

        mockMvc.perform(put("/api/v1/system/users/" + userId + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}")
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));

        // 缺 enabled 不能被默认成「停用」——那是最危险的一种默认值
        mockMvc.perform(put("/api/v1/system/users/" + userId + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .header("X-User-Id", CALLER_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(put("/api/v1/system/users/9999/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}")
                        .header("X-User-Id", CALLER_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40401));
    }

    // --- 夹具 ---

    private long createUser(String username, String role) throws Exception {
        mockMvc.perform(post("/api/v1/system/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","displayName":"张老师","password":"Passw0rd!",
                                 "dept":"软件学院","city":"南京","roles":["%s"]}
                                """.formatted(username, role))
                        .header("X-User-Id", CALLER_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(notNullValue()));
        return users.findAll().get(users.findAll().size() - 1).id();
    }
}
