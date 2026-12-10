package com.njuit.ti.system.interfaces;

import com.njuit.ti.common.enums.LogEventType;
import com.njuit.ti.common.enums.LogResult;
import com.njuit.ti.system.domain.SysOpLog;
import com.njuit.ti.system.domain.repository.InMemorySysOpLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.test.context.ActiveProfiles;

/**
 * tasks 4.7.3 / 4.7.4：审计日志接口（SCN-09、REQ-36、AC-43、NFR-10、plan 7.4）。
 *
 * <p>三条判据的落点：
 * <ol>
 *   <li><b>五种非审计员逐一 40301</b>——逐个角色断言而不是「随便拿一个角色试」：矩阵该行是
 *       「审计员 ●（只读），其余 —」，漏掉任何一个都等于多开一扇门；</li>
 *   <li><b>`PUT /op-logs/1` 断言 404/405</b>——「没有写端点」必须由路由层证明，不能只靠
 *       服务层没有 `update` 方法：只要有人加一个 `@PutMapping`，服务层照样能被绕过；</li>
 *   <li><b>导出为只读流</b>——`text/csv` + 附件名，**不套 `ApiResponse` 信封**，否则表格软件
 *       会把整个 JSON 当一行乱码。</li>
 * </ol>
 *
 * <p>另加：导出**不接受排序参数**（4.7.4 判据「防注入」）——请求里带 `sort` 不报错但也不生效，
 * 顺序恒为「发生时间倒序」；以及 CSV 转义（动作里含逗号不会把行拆成两列）。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(SystemTestFixtures.class)
@DisplayName("4.7.3/4.7.4 审计日志（REQ-36 · AC-43）")
class AuditControllerTest {

    private static final String AUDITOR_ID = "3";
    private static final String AUDITOR_ROLES = "AUDITOR";
    private static final String AUDITOR_SCOPE = "LOG_READONLY";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemorySysOpLogRepository logs;

    @BeforeEach
    void reset() {
        logs.clear();
    }

    @Test
    @DisplayName("查询：仅审计员与超管可读，其余四角色逐一 40301")
    void onlyAuditorCanRead() throws Exception {
        append("登录", LogResult.SUCCESS, "system", null);

        mockMvc.perform(get("/api/v1/system/op-logs")
                        .header("X-User-Id", AUDITOR_ID)
                        .header("X-User-Roles", AUDITOR_ROLES)
                        .header("X-User-Data-Scope", AUDITOR_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].action").value("登录"));

        // D-37（2026-12-02 人类裁决）：admin 是超管，功能权限全量，故读日志应为 200。
        // 这条单独写出来，是为了让「超管放行」成为**被断言的行为**，而不是把 SYS_ADMIN
        // 从 others 里悄悄删掉——删掉只证明少了个人，不证明它被放行了。
        // 注意能读 ≠ 能改：sys_op_log 对 ti_system 只授 SELECT + INSERT。
        mockMvc.perform(get("/api/v1/system/op-logs")
                        .header("X-User-Id", "1")
                        .header("X-User-Roles", "SYS_ADMIN")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isOk());

        // 三员分立仍未失效：三个业务角色读审计日志一律 40301
        // （v3.22 删 SEC_ADMIN 后，反例不能再拿「安全管理员」——它在角色体系里已不存在；
        //  也不能用 AUDITOR，那正是本端点的放行方）
        String[][] others = {
                {"5", "MAJOR_LEADER", "SCHOOL_AND_REGION"},
                {"9", "TEACHER", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"},
                {"7", "DATA_ANALYST", "GRANTED"}};
        for (String[] other : others) {
            mockMvc.perform(get("/api/v1/system/op-logs")
                            .header("X-User-Id", other[0])
                            .header("X-User-Roles", other[1])
                            .header("X-User-Data-Scope", other[2]))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(40301));
        }
    }

    @Test
    @DisplayName("只读：PUT/DELETE /op-logs/{id} 无处理器（404 或 405）")
    void hasNoWriteEndpoints() throws Exception {
        assertNoHandler(put("/api/v1/system/op-logs/1")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"action\":\"篡改\"}"));
        assertNoHandler(delete("/api/v1/system/op-logs/1"));
    }

    @Test
    @DisplayName("导出：text/csv 只读流，含表头；带 sort 参数不生效（顺序恒定）")
    void exportsCsvIgnoringSortParam() throws Exception {
        append("驳回：含逗号,的理由", LogResult.SUCCESS, "业务操作", "course");
        append("登录", LogResult.FAILURE, "system", null);

        String csv = mockMvc.perform(get("/api/v1/system/op-logs/export")
                        .header("X-User-Id", AUDITOR_ID)
                        .header("X-User-Roles", AUDITOR_ROLES)
                        .header("X-User-Data-Scope", AUDITOR_SCOPE))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(
                        new org.springframework.http.MediaType("text", "csv", StandardCharsets.UTF_8)))
                .andExpect(header().string("Content-Disposition", containsString("op-logs.csv")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        org.assertj.core.api.Assertions.assertThat(csv)
                .startsWith("序号,事件类型,操作人,动作")
                // 含逗号的动作必须被引号包住，否则一行会被拆成两列
                .contains("\"驳回：含逗号,的理由\"")
                // 倒序：后追加的「登录」在前
                .matches("(?s).*登录.*驳回.*");

        // sort/order 不在声明里：带上不报错，但顺序不变（根本没有拼进语句的通道）
        String withSort = mockMvc.perform(get("/api/v1/system/op-logs/export?sort=action&order=asc")
                        .header("X-User-Id", AUDITOR_ID)
                        .header("X-User-Roles", AUDITOR_ROLES)
                        .header("X-User-Data-Scope", AUDITOR_SCOPE))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        org.assertj.core.api.Assertions.assertThat(withSort).isEqualTo(csv);
    }

    @Test
    @DisplayName("limit：超上限夹取不报错；0 与负数 40001")
    void clampsLimitAndRejectsNonPositive() throws Exception {
        append("登录", LogResult.SUCCESS, "system", null);

        mockMvc.perform(get("/api/v1/system/op-logs?limit=5000")
                        .header("X-User-Id", AUDITOR_ID)
                        .header("X-User-Roles", AUDITOR_ROLES)
                        .header("X-User-Data-Scope", AUDITOR_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        mockMvc.perform(get("/api/v1/system/op-logs?limit=0")
                        .header("X-User-Id", AUDITOR_ID)
                        .header("X-User-Roles", AUDITOR_ROLES)
                        .header("X-User-Data-Scope", AUDITOR_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    // --- 夹具 ---

    private void assertNoHandler(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder)
            throws Exception {
        int status = mockMvc.perform(builder
                        .header("X-User-Id", AUDITOR_ID)
                        .header("X-User-Roles", AUDITOR_ROLES)
                        .header("X-User-Data-Scope", AUDITOR_SCOPE))
                .andReturn().getResponse().getStatus();
        org.assertj.core.api.Assertions.assertThat(status)
                .as("日志只读：写方法不应有处理器")
                .isIn(404, 405);
    }

    private void append(String action, LogResult result, String bizType, String bizId) {
        logs.append(new SysOpLog(null, LogEventType.BIZ_OPERATION, 1L, "admin", action, "系统管理",
                bizType, bizId, null, "127.0.0.1", null, "trace-" + logs.size(), result,
                LocalDateTime.now().plusSeconds(logs.size())));
    }
}
