package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.analysis.application.ExtractRetryTriggerService;
import com.njuit.ti.analysis.domain.extract.ExtractRetryCandidate;
import com.njuit.ti.analysis.domain.port.CooccurrenceReader;
import com.njuit.ti.analysis.domain.port.FakeCooccurrenceReader;
import com.njuit.ti.analysis.domain.port.FakePendingExtractReader;
import com.njuit.ti.analysis.domain.port.FakeSkillTagReader;
import com.njuit.ti.common.enums.SkillExtractState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.test.context.ActiveProfiles;

/**
 * tasks 4.4.5 / 4.4.6：技能共现与补抽（SCN-04、REQ-17/21、AC-22/AC-26/AC-58、D-31）。
 *
 * <p>三条判据的落点：
 * <ol>
 *   <li><b>共现是平铺 Items，不是矩阵</b>——逐条断言 `items[i]` 是「标签 + 次数 + 支持度」的
 *       一维结构，并反向断言响应里没有 `matrix` 字段（D-31 把 N×N 移出本期，接口形状
 *       是最难违反的那道门）；</li>
 *   <li><b>`tagId` 不存在是 404</b>——不是空列表。空列表是「这技能没共现」这个**正常结论**，
 *       拿它回答不存在的 id 会让用户以为分析跑过了（判据原文「不返回空列表」）；</li>
 *   <li><b>补抽返回受理</b>——响应只有「读到几条 / 受理几条 / 回写几批」，
 *       不含任何抽取结果（判据原文「返回受理而非同步结果」）。</li>
 * </ol>
 *
 * <p><b>没有 `GET /tags/unmapped`</b>：该端点已在 4.3.5 由 `ti-governance` 实现，
 * 按人类裁决只留一处（tasks P-62）。本类因此只覆盖共现与补抽两个端点。
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(AnalysisTestFixtures.class)
@DisplayName("4.4.5/4.4.6 技能共现与补抽（REQ-17/21 · AC-58 · D-31）")
@ActiveProfiles("test")
class SkillControllerTest {

    private static final String ANALYST_ID = "7";
    private static final String ANALYST_ROLES = "DATA_ANALYST";
    private static final String ANALYST_SCOPE = "GRANTED";
    private static final String WINDOW = "from=2026-01&to=2026-03";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FakeCooccurrenceReader cooccurrenceReader;

    @Autowired
    private FakeSkillTagReader skillTagReader;

    @Autowired
    private FakePendingExtractReader pendingExtractReader;

    @BeforeEach
    void reset() {
        pendingExtractReader.clear();
    }

    // --- 4.4.5 共现 ---

    @Test
    @DisplayName("共现：flat items（标签 + 次数 + 支持度），响应不含矩阵结构")
    void cooccurrenceIsFlat() throws Exception {
        skillTagReader.withTag(1);
        cooccurrenceReader.withRows(List.of(
                new CooccurrenceReader.Cooccurrence(2, "Spring", 80, 0.4),
                new CooccurrenceReader.Cooccurrence(3, "MySQL", 50, 0.25)));

        mockMvc.perform(get("/api/v1/analysis/skills/1/cooccurrence?" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.tagId").value(1))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].tagId").value(2))
                .andExpect(jsonPath("$.data.items[0].name").value("Spring"))
                .andExpect(jsonPath("$.data.items[0].count").value(80))
                .andExpect(jsonPath("$.data.items[0].support").value(0.4))
                // D-31：没有 N×N 矩阵这一层
                .andExpect(jsonPath("$.data.matrix").doesNotExist());
    }

    @Test
    @DisplayName("共现：tagId 不存在 → 40401（不是空列表）")
    void cooccurrenceOnUnknownTagIs404() throws Exception {
        cooccurrenceReader.withRows(List.of());

        mockMvc.perform(get("/api/v1/analysis/skills/999/cooccurrence?" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40401));
    }

    @Test
    @DisplayName("共现：tagId 非正 40001；topN 非正 40001")
    void cooccurrenceRejectsBadParams() throws Exception {
        skillTagReader.withTag(1);

        mockMvc.perform(get("/api/v1/analysis/skills/0/cooccurrence?" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(get("/api/v1/analysis/skills/1/cooccurrence?topN=0&" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    /**
     * tasks 6.8.7：**缺时间窗必须 40001**，不得退化为全量查询（AC-13）。
     *
     * <p>这一条是前端契约的锚点：`SkillAnalysisView` / `ShortageView` 曾只传 `topN`，
     * 于是每次查询都撞在这条上。用例把「不带 from/to 会被拒」钉死，前端新增调用方
     * 一旦忘传区间，最先看到的应当是这里红，而不是页面上那句红字。
     */
    @Test
    @DisplayName("共现：缺 from/to → 40001（AC-13，不退化为全量）")
    void cooccurrenceRequiresTimeWindow() throws Exception {
        skillTagReader.withTag(1);

        mockMvc.perform(get("/api/v1/analysis/skills/1/cooccurrence?topN=10")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        // 只给一端也不行
        mockMvc.perform(get("/api/v1/analysis/skills/1/cooccurrence?from=2026-01&topN=10")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    // --- 4.4.5 补抽 ---

    @Test
    @DisplayName("补抽：2 条到期 → 受理 2 条、回写 1 批，响应不含抽取结果")
    void retryAcceptsAndPlans() throws Exception {
        pendingExtractReader
                .withCandidate(new ExtractRetryCandidate(1, SkillExtractState.NOT_EXTRACTED, 0))
                .withCandidate(new ExtractRetryCandidate(2, SkillExtractState.NOT_EXTRACTED, 2));

        mockMvc.perform(post("/api/v1/analysis/extract/retry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.readCount").value(2))
                .andExpect(jsonPath("$.data.acceptedCount").value(2))
                .andExpect(jsonPath("$.data.batches").value(1))
                .andExpect(jsonPath("$.data.failedBatches.length()").value(0))
                // 受理 ≠ 抽取完成：响应里不该出现任何抽取结果字段
                .andExpect(jsonPath("$.data.extractedTags").doesNotExist());
    }

    @Test
    @DisplayName("补抽：无可补抽行 → 受理 0、0 批（不是失败）")
    void retryWithNoCandidates() throws Exception {
        mockMvc.perform(post("/api/v1/analysis/extract/retry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.readCount").value(0))
                .andExpect(jsonPath("$.data.acceptedCount").value(0))
                .andExpect(jsonPath("$.data.batches").value(0));
    }

    @Test
    @DisplayName("补抽：limit 缺省 100、超上限夹到 500、非正数 40001")
    void retryClampsLimit() throws Exception {
        mockMvc.perform(post("/api/v1/analysis/extract/retry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"limit\":1000}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk());
        assertThat(pendingExtractReader.lastLimit())
                .isEqualTo(ExtractRetryTriggerService.MAX_LIMIT);

        mockMvc.perform(post("/api/v1/analysis/extract/retry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk());
        assertThat(pendingExtractReader.lastLimit()).isEqualTo(SkillController.DEFAULT_RETRY_LIMIT);

        mockMvc.perform(post("/api/v1/analysis/extract/retry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"limit\":0}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    // --- 权限 ---

    @Test
    @DisplayName("权限：教师可读共现但不可触发补抽；审计员两者皆不可")
    void enforcesMatrixRoles() throws Exception {
        skillTagReader.withTag(1);

        mockMvc.perform(get("/api/v1/analysis/skills/1/cooccurrence?" + WINDOW)
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/analysis/extract/retry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));

        mockMvc.perform(get("/api/v1/analysis/skills/1/cooccurrence?" + WINDOW)
                        .header("X-User-Id", "3")
                        .header("X-User-Roles", "AUDITOR")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }
}
