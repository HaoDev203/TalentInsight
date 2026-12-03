package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.analysis.domain.gap.DemandSnapshot;
import com.njuit.ti.analysis.domain.gap.SupplySnapshot;
import com.njuit.ti.analysis.domain.port.FakeCourseCoverageReader;
import com.njuit.ti.analysis.domain.port.FakeDemandTagSource;
import com.njuit.ti.analysis.infra.llm.FakeLlmClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.test.context.ActiveProfiles;

/**
 * tasks 4.4.11 / 4.4.12：课程缺口分析（SCN-07、REQ-27、AC-33/34/35、plan 6.2）。
 *
 * <p>判据里最容易被做错的一条：**两种失败态都必须是 HTTP 200**。
 * `依据不足` 与 `分析不可用` 是业务状态（请求合法、服务跑完、结论是「算不出来」），
 * 用 5xx 会让前端弹故障框并让人报障，而这时的正确动作是「补数据」或「等模型恢复」（BI-09/BI-12）。
 *
 * <p>第二条：教师能看结论，但**看得到的东西里不能有企业明细**。本接口的响应模型只有
 * `postCount`/`enterpriseCount` 两个计数，从结构上就拿不到企业名与原始帖 id——用例按
 * 「响应体里不出现 postId / enterpriseName 字样」断言，防止将来有人往里加字段。
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(AnalysisTestFixtures.class)
@DisplayName("4.4.11/4.4.12 课程缺口分析（REQ-27 · AC-33/34/35）")
@ActiveProfiles("test")
class CurriculumGapControllerTest {

    private static final String ANALYST_ID = "7";
    private static final String ANALYST_ROLES = "DATA_ANALYST";
    private static final String ANALYST_SCOPE = "GRANTED";
    private static final String WINDOW = "from=2026-01&to=2026-03";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FakeLlmClient llm;

    @Autowired
    private FakeDemandTagSource demand;

    @Autowired
    private FakeCourseCoverageReader coverage;

    @Test
    @DisplayName("正常：status=正常、gaps 非空、basis 三项计数齐备")
    void returnsGapsWhenEvidenceIsSufficient() throws Exception {
        givenDemand("v-ok");
        givenSupply("v-ok");
        llm.returning("""
                {"gaps":[
                  {"title":"云原生与容器方向","tagIds":[1,2],"partiallyCoveredCourses":["Java 程序设计"]},
                  {"title":"数据平台方向","tagIds":[11,12],"partiallyCoveredCourses":[]}
                ]}
                """);

        mockMvc.perform(get("/api/v1/analysis/curriculum-gap?" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("正常"))
                .andExpect(jsonPath("$.data.gaps.length()").value(2))
                .andExpect(jsonPath("$.data.gaps[0].title").value("云原生与容器方向"))
                .andExpect(jsonPath("$.data.gaps[0].tagIds.length()").value(2))
                .andExpect(jsonPath("$.data.gaps[0].partiallyCoveredCourses[0]").value("Java 程序设计"))
                .andExpect(jsonPath("$.data.basis.hotTagCount").value(10))
                .andExpect(jsonPath("$.data.basis.shortageTagCount").value(5))
                .andExpect(jsonPath("$.data.basis.coveredTagCount").value(4));
    }

    @Test
    @DisplayName("AI 不可用：HTTP 200 + status=分析不可用 + reason 非空（不走 5xx）")
    void unavailableIsBusinessState() throws Exception {
        givenDemand("v-ai-down");
        givenSupply("v-ai-down");
        llm.failing("模型超时（模拟）");

        mockMvc.perform(get("/api/v1/analysis/curriculum-gap?" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("分析不可用"))
                .andExpect(jsonPath("$.data.reason").value(notNullValue()))
                // 非正常态不得带 gaps：空数组冒充「没有缺口」是 BI-12 的反面
                .andExpect(jsonPath("$.data.gaps.length()").value(0));
    }

    @Test
    @DisplayName("依据不足：HTTP 200 + status=依据不足 + reason 点名缺什么")
    void insufficientIsBusinessState() throws Exception {
        demand.withDataVersion("v-no-supply").withHotTags(List.of(
                        new DemandSnapshot.HotTag(1L, "Java", 9.0),
                        new DemandSnapshot.HotTag(2L, "Spring", 8.0),
                        new DemandSnapshot.HotTag(3L, "MySQL", 7.0)))
                .withShortageTags(List.of());
        // 供给侧为空 → 无从判断「缺什么方向的课」，必须先于模型调用判定
        coverage.withDataVersion("v-no-supply").withCourses(List.of()).withCoveredTags(List.of());

        mockMvc.perform(get("/api/v1/analysis/curriculum-gap?" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("依据不足"))
                .andExpect(jsonPath("$.data.reason").value(containsString("依据不足")))
                .andExpect(jsonPath("$.data.gaps.length()").value(0));
    }

    @Test
    @DisplayName("topN 非正数 40001；缺时间窗 40001")
    void rejectsBadParameters() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/curriculum-gap?topN=0&" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(get("/api/v1/analysis/curriculum-gap?topN=10")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("教师可看结论，但响应里没有企业明细字段（4.3 数据边界）")
    void teacherSeesAggregateOnly() throws Exception {
        givenDemand("v-teacher");
        givenSupply("v-teacher");
        llm.returning("""
                {"gaps":[{"title":"云原生方向","tagIds":[1],"partiallyCoveredCourses":[]}]}
                """);

        mockMvc.perform(get("/api/v1/analysis/curriculum-gap?" + WINDOW)
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("正常"))
                // 结构上就没有企业名与原始帖 id：断言响应体不出现这两个字样
                .andExpect(content().string(not(containsString("enterpriseName"))))
                .andExpect(content().string(not(containsString("postId"))));
    }

    @Test
    @DisplayName("权限：安全管理员与审计员不可读，超管放行（D-37）")
    void rejectsNonBusinessRoles() throws Exception {
        // 反例用 SEC_ADMIN：D-37 之后 SYS_ADMIN 放行，继续拿它当反例只会验到「超管能用」
        mockMvc.perform(get("/api/v1/analysis/curriculum-gap?" + WINDOW)
                        .header("X-User-Id", "2")
                        .header("X-User-Roles", "SEC_ADMIN")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));

        mockMvc.perform(get("/api/v1/analysis/curriculum-gap?" + WINDOW)
                        .header("X-User-Id", "8")
                        .header("X-User-Roles", "AUDITOR")
                        .header("X-User-Data-Scope", "LOG_READONLY"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));

        mockMvc.perform(get("/api/v1/analysis/curriculum-gap?" + WINDOW)
                        .header("X-User-Id", "1")
                        .header("X-User-Roles", "SYS_ADMIN")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isOk());
    }

    /** 需求侧：10 个热度标签 + 5 个紧缺标签（阈值 3 以上，够归纳）。 */
    private void givenDemand(String dataVersion) {
        List<DemandSnapshot.HotTag> hot = new ArrayList<>();
        for (long id = 1; id <= 10; id++) {
            hot.add(new DemandSnapshot.HotTag(id, "热词" + id, 10.0 - id));
        }
        List<DemandSnapshot.ShortageTag> shortage = new ArrayList<>();
        for (long id = 11; id <= 15; id++) {
            shortage.add(new DemandSnapshot.ShortageTag(id, "紧缺词" + id));
        }
        demand.withDataVersion(dataVersion).withHotTags(hot).withShortageTags(shortage)
                .withDefaultSupport(12, 5);
    }

    /** 供给侧：1 门课程覆盖 4 个标签。 */
    private void givenSupply(String dataVersion) {
        coverage.withDataVersion(dataVersion)
                .withCourses(List.of(new SupplySnapshot.Course(100L, "CS101", "Java 程序设计",
                        List.of(1L, 2L, 3L, 4L))))
                .withCoveredTags(List.of(
                        new SupplySnapshot.CoveredTag(1L, "Java", List.of("Java 程序设计")),
                        new SupplySnapshot.CoveredTag(2L, "Spring", List.of("Java 程序设计")),
                        new SupplySnapshot.CoveredTag(3L, "MySQL", List.of("Java 程序设计")),
                        new SupplySnapshot.CoveredTag(4L, "Git", List.of("Java 程序设计"))));
    }
}
