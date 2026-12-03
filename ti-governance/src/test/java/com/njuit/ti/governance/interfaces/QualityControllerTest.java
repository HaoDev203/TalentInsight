package com.njuit.ti.governance.interfaces;

import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.enums.IssueStatus;
import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.PostRecord;
import com.njuit.ti.governance.domain.repository.InMemoryDqIssueRepository;
import com.njuit.ti.governance.domain.repository.InMemoryJobPostQuery;
import java.time.LocalDateTime;
import java.util.List;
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
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * tasks 4.3.3 / 4.3.4：台账、处理留痕与逐条溯源（SCN-02、REQ-06~09、AC-12、plan 6.2）。
 *
 * <p>四条判据钉在这里：
 * <ol>
 *   <li><b>台账可筛可分页</b>——`status` 缺省是「未结案」而不是「全部」，已结案的要显式筛；
 *       `issueType` 单值筛选；`total` 是筛选后的总数；</li>
 *   <li><b>处理留痕</b>——处理人取身份头（不接受前端传参）、结案必写结论、已结案再处理 → 40901；</li>
 *   <li><b>溯源三要素</b>——渠道 / 采集时间 / 原文链接；`fixes` 给出该帖的前后对照；
 *       `snapshots` 只有当前一版（`job_post_history` 已裁，不编造历史）；</li>
 *   <li><b>无删除端点</b>——`DELETE /dq-issues/{id}` 返回 405；台账只增不删，误报的出口是结案。</li>
 * </ol>
 *
 * <p>权限：查看按「处理台账查看」的 ○ 四角色（含审计员只读），处理归数据分析员；教师两处都 —。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(GovernanceTestFixtures.class)
@DisplayName("4.3.3/4.3.4 质量台账与溯源（REQ-09 · AC-12）")
class QualityControllerTest {

    private static final String ANALYST_ID = "7";
    private static final String ANALYST_ROLES = "DATA_ANALYST";
    private static final String ANALYST_SCOPE = "GRANTED";

    private static final LocalDateTime PUBLISHED = LocalDateTime.of(2026, 11, 20, 9, 30);
    private static final LocalDateTime COLLECTED = LocalDateTime.of(2026, 11, 21, 8, 0);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemoryDqIssueRepository issues;

    @Autowired
    private InMemoryJobPostQuery posts;

    @BeforeEach
    void setUp() {
        issues.clear();
        posts.clear();
    }

    @Test
    @DisplayName("列表：缺省只回未结案，分页 total 为筛选后总数，ruleId 为 null 表示人工发现")
    void listsOpenIssuesByDefault() throws Exception {
        saveIssue(1L, 11L, null, QualityIssueType.MISSING, "headcount", null, null);
        saveIssue(2L, 12L, 3L, QualityIssueType.ABNORMAL, "salaryMin", "10000", "9000");
        DqIssue settled = saveIssue(3L, 13L, null, QualityIssueType.DUPLICATE, null, null, null);
        settled.handle(9L, IssueStatus.IGNORED, "样本帖，保留");
        issues.saveAll(List.of(settled));

        mockMvc.perform(get("/api/v1/governance/dq-issues")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                // 已结案的那条不在缺省视图里：台账页打开时看的是待办
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.list[0].ruleId").value(nullValue()))
                .andExpect(jsonPath("$.data.list[1].ruleId").value("3"))
                .andExpect(jsonPath("$.data.list[1].issueType").value("异常"));
    }

    @Test
    @DisplayName("列表：status 与 issueType 可筛，未知取值 40001 并回显原值")
    void filtersByStatusAndType() throws Exception {
        saveIssue(1L, 11L, null, QualityIssueType.MISSING, "headcount", null, null);
        DqIssue settled = saveIssue(2L, 12L, null, QualityIssueType.MISSING, "salaryMin", null, null);
        settled.handle(9L, IssueStatus.HANDLED, "已补录薪资");
        issues.saveAll(List.of(settled));

        mockMvc.perform(get("/api/v1/governance/dq-issues")
                        .param("status", "已处理")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].status").value("已处理"));

        mockMvc.perform(get("/api/v1/governance/dq-issues")
                        .param("issueType", "缺失")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                // 未结案里只有 1 条缺失（另一条已结案，不在缺省视图）
                .andExpect(jsonPath("$.data.total").value(1));

        mockMvc.perform(get("/api/v1/governance/dq-issues")
                        .param("status", "已修复")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("已修复")));
    }

    @Test
    @DisplayName("处理：结案写处理人/结论/状态，处理人取身份头")
    void handlesIssueWithTrace() throws Exception {
        DqIssue issue = saveIssue(1L, 11L, null, QualityIssueType.MISSING, "headcount", null, null);

        mockMvc.perform(post("/api/v1/governance/dq-issues/" + issue.id() + "/handle")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"已处理\",\"remark\":\"已向企业确认补录\"}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("已处理"))
                .andExpect(jsonPath("$.data.handleRemark").value("已向企业确认补录"));

        DqIssue after = issues.findById(issue.id()).orElseThrow();
        assertThat(after.handlerId()).isEqualTo(7L);
        assertThat(after.handleResult()).isEqualTo("已向企业确认补录");
        assertThat(after.handledAt()).isNotNull();
    }

    @Test
    @DisplayName("处理：认领不强求结论；已结案再处理 40901；缺动作 40001")
    void rejectsBadHandleTransitions() throws Exception {
        DqIssue issue = saveIssue(1L, 11L, null, QualityIssueType.MISSING, "headcount", null, null);

        mockMvc.perform(post("/api/v1/governance/dq-issues/" + issue.id() + "/handle")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"处理中\"}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("处理中"));

        mockMvc.perform(post("/api/v1/governance/dq-issues/" + issue.id() + "/handle")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"已忽略\"}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("结论")));

        mockMvc.perform(post("/api/v1/governance/dq-issues/" + issue.id() + "/handle")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"已处理\",\"remark\":\"补录完成\"}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/governance/dq-issues/" + issue.id() + "/handle")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"已处理\",\"remark\":\"再来一次\"}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40901));

        mockMvc.perform(post("/api/v1/governance/dq-issues/" + issue.id() + "/handle")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("溯源：渠道/采集时间/原文链接三要素齐备，fixes 给该帖的前后对照")
    void tracesPostWithThreeElements() throws Exception {
        PostRecord post = posts.insert(postRecord(21L));
        saveIssue(1L, 21L, 3L, QualityIssueType.ABNORMAL, "salaryMin", "10000", "9000");

        mockMvc.perform(get("/api/v1/governance/posts/" + post.id() + "/trace")
                        .header("X-User-Id", "8")
                        .header("X-User-Roles", "AUDITOR")
                        .header("X-User-Data-Scope", "LOG_READONLY"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.source.channel").value("招聘平台公开信息"))
                .andExpect(jsonPath("$.data.source.collectTime").value("2026-11-21T08:00:00"))
                .andExpect(jsonPath("$.data.source.origin").value("https://example.com/job/21"))
                // 当前采集版本只有一条：job_post_history 已裁，不复制同一条冒充历史
                .andExpect(jsonPath("$.data.snapshots.length()").value(1))
                .andExpect(jsonPath("$.data.snapshots[0].snapshotVersion").value(1))
                .andExpect(jsonPath("$.data.fixes.length()").value(1))
                .andExpect(jsonPath("$.data.fixes[0].fieldName").value("salaryMin"))
                .andExpect(jsonPath("$.data.fixes[0].beforeValue").value("10000"))
                .andExpect(jsonPath("$.data.fixes[0].afterValue").value("9000"));
    }

    @Test
    @DisplayName("溯源：帖子不存在 40001")
    void rejectsUnknownPost() throws Exception {
        mockMvc.perform(get("/api/v1/governance/posts/999/trace")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("无删除端点：DELETE 落到 404（该 URI 根本没有处理器，台账只增不删）")
    void hasNoDeleteEndpoint() throws Exception {
        mockMvc.perform(delete("/api/v1/governance/dq-issues/1")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                // 4.3.3 判据允许 404/405 二选一：台账连「按 id 查一条」都没有，故该 URI 无处理器 → 404；
                // 若将来补了 GET /dq-issues/{id}，同一断言会变成 405——两种都说明「没有删除这回事」
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("权限：教师查看台账 40301，审计员可读但不可处理")
    void enforcesMatrixRoles() throws Exception {
        mockMvc.perform(get("/api/v1/governance/dq-issues")
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));

        DqIssue issue = saveIssue(1L, 11L, null, QualityIssueType.MISSING, "headcount", null, null);
        mockMvc.perform(post("/api/v1/governance/dq-issues/" + issue.id() + "/handle")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"已忽略\",\"remark\":\"审计员不该能改\"}")
                        .header("X-User-Id", "8")
                        .header("X-User-Roles", "AUDITOR")
                        .header("X-User-Data-Scope", "LOG_READONLY"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    /**
     * 插一条台账；**id 由用例显式给定**。
     *
     * <p>不让替身自动补号：自动补号后要看返回值才知道 id，而端口只有「按条件取一页」——
     * 靠取回末一条反推 id 在多用例并存时会指错行，排查起来像是「接口把数据写错了」。
     */
    private DqIssue saveIssue(long id, Long recordId, Long ruleId, QualityIssueType type,
                              String field, String before, String after) {
        DqIssue issue = new DqIssue(id, 1L, ruleId, type, "job_post", recordId, field,
                "问题描述（" + type.code() + "）", before, after);
        issues.saveAll(List.of(issue));
        return issue;
    }

    private static PostRecord postRecord(long id) {
        return new PostRecord(id, 100L, SourceChannel.RECRUITMENT_PLATFORM,
                "https://example.com/job/" + id, null, PUBLISHED, COLLECTED,
                "南京某某科技有限公司", "Java 开发工程师", "南京",
                3, 10000, 15000, EducationLevel.BACHELOR, ExperienceLevel.ONE_TO_THREE_YEARS, 1);
    }
}
