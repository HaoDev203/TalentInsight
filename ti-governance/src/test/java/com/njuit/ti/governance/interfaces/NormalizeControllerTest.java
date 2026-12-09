package com.njuit.ti.governance.interfaces;

import com.njuit.ti.common.enums.NormalizeMode;
import com.njuit.ti.common.enums.PositionCategory;
import com.njuit.ti.common.enums.PositionCreatedSource;
import com.njuit.ti.common.enums.PositionStatus;
import com.njuit.ti.governance.domain.JobTitle;
import com.njuit.ti.governance.domain.StandardPosition;
import com.njuit.ti.governance.domain.repository.InMemoryJobTitleRepository;
import com.njuit.ti.governance.domain.repository.InMemoryStandardPositionRepository;
import java.time.LocalDateTime;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * tasks 4.3.1：岗位归一的列表与确认（SCN-02、REQ-05、AC-06、plan 6.2）。
 *
 * <p>三条判据钉在这里：
 * <ol>
 *   <li><b>待归一响应含 reason</b>——有建议时 `reason` 说明「为什么命中」（精确名 / 别名 / 关键词），
 *       无建议时必须带 `suggestionReason` 说明「三级都没命中」。两者都空的界面只剩一个空白格，
 *       排查时分不清「没算」还是「算了没命中」；</li>
 *   <li><b>确认写三个留痕字段</b>——`std_position_id` 与 `normalize_mode` / `normalized_by` /
 *       `normalized_at` 同写（`ck_jt_13`「同空同非空」）；归一方式由服务层重算建议后判定，
 *       前端传什么都不影响；</li>
 *   <li><b>重复确认 40901</b>——条件更新（`WHERE std_position_id IS NULL`），后到者失败，
 *       且**不覆盖**前一次的选择与留痕。</li>
 * </ol>
 *
 * <p>权限：spec 4.4「岗位归一确认」只有数据分析员为 ●，故另有用例验证教师被拒（40301）。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(GovernanceTestFixtures.class)
@DisplayName("4.3.1 岗位归一（REQ-05 · AC-06）")
class NormalizeControllerTest {

    private static final String ANALYST_ID = "7";
    private static final String ANALYST_ROLES = "DATA_ANALYST";
    private static final String ANALYST_SCOPE = "GRANTED";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemoryJobTitleRepository jobTitles;

    @Autowired
    private InMemoryStandardPositionRepository positions;

    @BeforeEach
    void setUp() {
        jobTitles.clear();
        positions.clear();
        positions.insert(position("Java 开发工程师"));
        positions.insert(position("前端开发工程师"));
        positions.insert(position("数据分析师"));
    }

    @Test
    @DisplayName("列表：命中给建议 + 理由，未命中给原因，两者必居其一")
    void pendingCarriesReasonOrSuggestion() throws Exception {
        jobTitles.insert("Java 开发工程师", 1L);
        jobTitles.insert("行政专员", 2L);

        mockMvc.perform(get("/api/v1/governance/job-titles/pending")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(2))
                // 第 1 条：与库里的标准岗位精确同名，理由与目标岗位名都要给。
                // 这里刻意不用「Java 开发」这类别名写法：别名/关键词没有列（DB-CUT-03），
                // 本期只有精确名一级能自动命中；用别名写法断言「有建议」会让本用例
                // 依赖一份真实运行时不存在的候选（v4.88 订正，见 P-72）。
                .andExpect(jsonPath("$.data.list[0].rawName").value("Java 开发工程师"))
                .andExpect(jsonPath("$.data.list[0].suggestions[0].stdPositionId").value("1"))
                .andExpect(jsonPath("$.data.list[0].suggestions[0].positionName").value("Java 开发工程师"))
                .andExpect(jsonPath("$.data.list[0].suggestions[0].reason")
                        .value(org.hamcrest.Matchers.containsString("精确名")))
                .andExpect(jsonPath("$.data.list[0].suggestionReason").doesNotExist())
                // 第 2 条：三级都没命中 → 空建议 + 明确原因，不得硬凑最近项
                .andExpect(jsonPath("$.data.list[1].suggestions").isEmpty())
                .andExpect(jsonPath("$.data.list[1].suggestionReason").value(
                        org.hamcrest.Matchers.containsString("未命中")));
    }

    @Test
    @DisplayName("列表：keyword 筛选与分页都下推，total 是筛选后的总数")
    void pendingFiltersByKeywordAndPages() throws Exception {
        jobTitles.insert("Java 开发工程师", 1L);
        jobTitles.insert("Java 架构师", 2L);
        jobTitles.insert("前端开发工程师", 3L);

        mockMvc.perform(get("/api/v1/governance/job-titles/pending")
                        .param("keyword", "Java")
                        .param("page", "1")
                        .param("size", "1")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                // total 是「命中 keyword 的总数」而不是「本页条数」，否则翻页器永远只有一页
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.list.length()").value(1))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(1));
    }

    @Test
    @DisplayName("确认：写目标岗位与三个留痕字段，方式记「系统建议采纳」")
    void confirmWritesTargetAndTrace() throws Exception {
        JobTitle pending = jobTitles.insert("Java 开发工程师", 1L);

        mockMvc.perform(post("/api/v1/governance/job-titles/" + pending.id() + "/normalize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stdPositionId\":1,\"note\":\"与标准岗位同名\"}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.normalizedAt").value(GovernanceTestFixtures.FIXED_NOW));

        JobTitle after = jobTitles.findById(pending.id()).orElseThrow();
        assertThat(after.stdPositionId()).isEqualTo(1L);
        assertThat(after.normalizeMode()).isEqualTo(NormalizeMode.SYSTEM_SUGGESTION);
        assertThat(after.normalizedBy()).as("操作人取自身份头，不接受前端传参").isEqualTo(7L);
        assertThat(after.normalizedAt())
                .isEqualTo(LocalDateTime.parse(GovernanceTestFixtures.FIXED_NOW));
        assertThat(jobTitles.findPendingNormalize(null, 0, 10).items()).isEmpty();
    }

    @Test
    @DisplayName("重复确认：40901，且不覆盖前一次的选择与留痕")
    void rejectsSecondConfirm() throws Exception {
        JobTitle pending = jobTitles.insert("Java 开发", 1L);
        mockMvc.perform(post("/api/v1/governance/job-titles/" + pending.id() + "/normalize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stdPositionId\":1}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/governance/job-titles/" + pending.id() + "/normalize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stdPositionId\":2}")
                        .header("X-User-Id", "8")
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40901));

        JobTitle after = jobTitles.findById(pending.id()).orElseThrow();
        assertThat(after.stdPositionId()).as("后到者不得覆盖").isEqualTo(1L);
        assertThat(after.normalizedBy()).isEqualTo(7L);
    }

    @Test
    @DisplayName("缺目标岗位：40001")
    void rejectsMissingTarget() throws Exception {
        JobTitle pending = jobTitles.insert("Java 开发", 1L);

        mockMvc.perform(post("/api/v1/governance/job-titles/" + pending.id() + "/normalize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    /**
     * 下拉数据源（tasks 4.3.7）。这是本轮「页面能否真正操作」的关键一环：
     * 没有它，建议为空的条目在界面上连一个可选项都渲染不出来。
     *
     * <p>同时钉住「只列启用」与「只给三个展示字段」：停用岗不该出现在下拉里
     * （归过去等于把职位挂到一个不会出现在任何报表中的目标上）。
     */
    @Test
    @DisplayName("标准岗位下拉：只列启用项、带分类，非数据分析员 40301")
    void listsEnabledStandardPositions() throws Exception {
        positions.insert(new StandardPosition(null, "停用岗位", PositionCategory.SOFTWARE, null,
                PositionStatus.DISABLED, PositionCreatedSource.SYSTEM_BASELINE));

        mockMvc.perform(get("/api/v1/governance/std-positions")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                // setUp 里种了三条启用岗位；停用的那条不得出现
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[?(@.name=='停用岗位')]").isEmpty())
                .andExpect(jsonPath("$.data[0].id").isNotEmpty())
                .andExpect(jsonPath("$.data[0].category").value("软件研发"));

        mockMvc.perform(get("/api/v1/governance/std-positions")
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    @Test
    @DisplayName("教师调用：40301（矩阵该行只有数据分析员为 ●）")
    void rejectsNonAnalyst() throws Exception {
        mockMvc.perform(get("/api/v1/governance/job-titles/pending")
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    private static StandardPosition position(String name) {
        return new StandardPosition(null, name, PositionCategory.SOFTWARE, null,
                PositionStatus.ACTIVE, PositionCreatedSource.SYSTEM_BASELINE);
    }
}
