package com.njuit.ti.resource.interfaces;

import com.njuit.ti.resource.domain.repository.InMemoryCourseUpdateSuggestionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * tasks 4.5.5 / 4.5.6：课程更新建议的提交与审批（SCN-06、REQ-25/26、AC-31/AC-32）。
 *
 * <p>三条判据的落点：
 * <ol>
 *   <li><b>缺依据 → 40001</b>——REQ-25 原话「须附依据」。领域构造器用 IAE 表达，
 *       `CourseUpdateSuggestionService` 把它翻成 40001；**不翻的话全局兜底会报 50000**，
 *       用户填错却看到「服务异常」；</li>
 *   <li><b>自批 → 40301</b>——`CK-57`，领域先拦。**v3.12 起超管例外**：超管可审批
 *       包括自己提交的建议（人类裁决），负责人仍不可；接口层把 `auth.isSuperAdmin()`
 *       作为「是否允许自批」传给领域，不在这里重复判；</li>
 *   <li><b>审批记录审批人与时间</b>——两者都取自服务端（`AuthContext` 与领域状态转移时刻），
 *       报文里没有这两个字段；前端能传就能伪造「谁在什么时候批的」，留痕（AC-32）随之失效。</li>
 * </ol>
 *
 * <p>另加：终态改判 40901、驳回缺理由 40001、以及矩阵两行的分离
 * （教师能提不能批、负责人能批不能提）。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(ResourceTestFixtures.class)
@DisplayName("4.5.5/4.5.6 课程更新建议（REQ-25/26 · AC-31/AC-32）")
class CourseUpdateSuggestionControllerTest {

    private static final String TEACHER_ID = "9";
    private static final String TEACHER_ROLES = "TEACHER";
    private static final String TEACHER_SCOPE = "CAMPUS_DETAIL_OUTSIDE_AGGREGATE";
    private static final String OTHER_TEACHER_ID = "10";
    private static final String LEADER_ID = "5";
    private static final String LEADER_ROLES = "MAJOR_LEADER";
    private static final String LEADER_SCOPE = "ALL";
    private static final String ADMIN_ID = "1";
    private static final String ADMIN_ROLES = "SYS_ADMIN";
    private static final String ADMIN_SCOPE = "ALL";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemoryCourseUpdateSuggestionRepository repository;

    @BeforeEach
    void reset() {
        repository.clear();
    }

    @Test
    @DisplayName("提交：缺依据 40001（REQ-25 须附依据），且不落库")
    void requiresBasis() throws Exception {
        mockMvc.perform(post("/api/v1/resource/course-suggestions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"courseId":1,"content":"建议增加云原生实验"}
                                """)
                        .header("X-User-Id", TEACHER_ID)
                        .header("X-User-Roles", TEACHER_ROLES)
                        .header("X-User-Data-Scope", TEACHER_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("依据")));

        mockMvc.perform(get("/api/v1/resource/course-suggestions")
                        .header("X-User-Id", TEACHER_ID)
                        .header("X-User-Roles", TEACHER_ROLES)
                        .header("X-User-Data-Scope", TEACHER_SCOPE))
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("提交：成功返回建议 id，列表可见，提交人取自身份头")
    void submitsAndLists() throws Exception {
        submit("建议增加云原生实验", "MET-07 热度前十里三项本校课程未覆盖");

        mockMvc.perform(get("/api/v1/resource/course-suggestions?status=待审批")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].status").value("待审批"))
                // 提交人来自 X-User-Id，报文里无法指定
                .andExpect(jsonPath("$.data[0].proposerId").value(9));
    }

    @Test
    @DisplayName("审批：负责人自批仍 40301（v3.12 只放超管），不写审批人")
    void rejectsSelfApproval() throws Exception {
        long suggestionId = submit("教师自己的建议", "依据：本学期实验课反馈");

        mockMvc.perform(post("/api/v1/resource/course-suggestions/" + suggestionId + "/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"approve\"}")
                        // 用同一个 id 审批自己的建议
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));

        mockMvc.perform(get("/api/v1/resource/course-suggestions")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(jsonPath("$.data[0].status").value("待审批"))
                // 审批被拒时不留半个审批痕迹：approverId 仍为 null（字段保留，不剔除）
                .andExpect(jsonPath("$.data[0].approverId").value(nullValue()));
    }

    @Test
    @DisplayName("审批：超管可审批自己提交的建议（v3.12），审批人=提交人也要留痕")
    void allowsSuperAdminSelfApproval() throws Exception {
        mockMvc.perform(post("/api/v1/resource/course-suggestions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"courseId":1,"content":"超管自己的建议","basis":"v3.12 人类裁决"}
                                """)
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isOk());

        long suggestionId = repository.find(null, null).get(0).id();

        mockMvc.perform(post("/api/v1/resource/course-suggestions/" + suggestionId + "/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"approve\"}")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isOk());

        // 留痕照旧：approverId 与 proposerId 都是 1，不因为「同一个人」就抹掉审批记录
        mockMvc.perform(get("/api/v1/resource/course-suggestions")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(jsonPath("$.data[0].status").value("已通过"))
                .andExpect(jsonPath("$.data[0].proposerId").value(1))
                .andExpect(jsonPath("$.data[0].approverId").value(1));
    }

    @Test
    @DisplayName("审批：通过后记录审批人与时间，状态变「已通过」")
    void approvesWithApproverAndTime() throws Exception {
        long suggestionId = submit("建议增加云原生实验", "依据：MET-07 热度与课程覆盖缺口");

        mockMvc.perform(post("/api/v1/resource/course-suggestions/" + suggestionId + "/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"approve\"}")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/resource/course-suggestions")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(jsonPath("$.data[0].status").value("已通过"))
                .andExpect(jsonPath("$.data[0].approverId").value(5))
                .andExpect(jsonPath("$.data[0].approvedAt").value(notNullValue()));
    }

    @Test
    @DisplayName("审批：驳回缺理由 40001；有理由则记录驳回理由")
    void rejectRequiresReason() throws Exception {
        long suggestionId = submit("建议增加云原生实验", "依据：MET-07 热度");

        mockMvc.perform(post("/api/v1/resource/course-suggestions/" + suggestionId + "/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"reject\"}")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(post("/api/v1/resource/course-suggestions/" + suggestionId + "/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"reject\",\"reason\":\"本学期学时已满\"}")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/resource/course-suggestions")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(jsonPath("$.data[0].status").value("已驳回"))
                .andExpect(jsonPath("$.data[0].rejectReason").value("本学期学时已满"));
    }

    @Test
    @DisplayName("审批：终态不可改判 40901；未知 decision 40001")
    void rejectsIllegalTransitionAndDecision() throws Exception {
        long suggestionId = submit("建议增加云原生实验", "依据：MET-07 热度");
        review(suggestionId, "approve");

        mockMvc.perform(post("/api/v1/resource/course-suggestions/" + suggestionId + "/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"reject\",\"reason\":\"反悔\"}")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40901));

        mockMvc.perform(post("/api/v1/resource/course-suggestions/" + suggestionId + "/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"maybe\"}")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("列表：未知状态 40001 并回显原值")
    void rejectsUnknownStatus() throws Exception {
        mockMvc.perform(get("/api/v1/resource/course-suggestions?status=已作废")
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("已作废")));
    }

    @Test
    @DisplayName("权限：教师能提不能批；负责人能批不能提")
    void separatesProposalAndReviewRoles() throws Exception {
        long suggestionId = submit("建议增加云原生实验", "依据：MET-07 热度");

        // 换个教师来批：不是提交人，但角色不够
        mockMvc.perform(post("/api/v1/resource/course-suggestions/" + suggestionId + "/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"approve\"}")
                        .header("X-User-Id", OTHER_TEACHER_ID)
                        .header("X-User-Roles", TEACHER_ROLES)
                        .header("X-User-Data-Scope", TEACHER_SCOPE))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));

        mockMvc.perform(post("/api/v1/resource/course-suggestions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"courseId":1,"content":"负责人想提建议","basis":"依据"}
                                """)
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    // --- 夹具 ---

    private long submit(String content, String basis) throws Exception {
        mockMvc.perform(post("/api/v1/resource/course-suggestions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"courseId":1,"content":"%s","basis":"%s"}
                                """.formatted(content, basis))
                        .header("X-User-Id", TEACHER_ID)
                        .header("X-User-Roles", TEACHER_ROLES)
                        .header("X-User-Data-Scope", TEACHER_SCOPE))
                .andExpect(status().isOk())
                // Long 按字符串下发（plan 6.1）
                .andExpect(jsonPath("$.data.suggestionId").value(notNullValue()));
        return repository.find(null, null).get(repository.find(null, null).size() - 1).id();
    }

    private void review(long suggestionId, String decision) throws Exception {
        mockMvc.perform(post("/api/v1/resource/course-suggestions/" + suggestionId + "/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"%s\"}".formatted(decision))
                        .header("X-User-Id", LEADER_ID)
                        .header("X-User-Roles", LEADER_ROLES)
                        .header("X-User-Data-Scope", LEADER_SCOPE))
                .andExpect(status().isOk());
    }
}
