package com.njuit.ti.governance.interfaces;

import com.njuit.ti.common.enums.RuleAction;
import com.njuit.ti.common.enums.RuleType;
import com.njuit.ti.governance.domain.CleaningRule;
import com.njuit.ti.governance.domain.repository.InMemoryCleaningRuleRepository;
import com.njuit.ti.governance.domain.repository.InMemoryDqIssueRepository;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * tasks 4.3.4：清洗规则执行（SCN-02、REQ-07、AC-10、P-59 ②）。
 *
 * <p>判据「规则执行接口返回命中数与 diff」拆成三条断言：
 * <ol>
 *   <li><b>命中数与变化数分开</b>——`hitCount` 是 `COUNT(*) by rule_id`（AC-10 的口径），
 *       `changedCount` 只算真的改写了值的行；「标记」类动作命中但不改值，两者必然不等；</li>
 *   <li><b>diff 带行号与前后值</b>——回退要按行号对齐，`rowIndex` 缺了就只能整批重跑；</li>
 *   <li><b>命中落台账</b>——`dq_issue` 按 `rule_id` 计得到同一个数，否则「命中数可查」只是接口自说。</li>
 * </ol>
 *
 * <p>三条拒绝路径也钉住：停用规则 40901、检测类规则 40001、留痕字段作目标 40001。
 * 权限按 spec 4.4「质量检测 / 清洗 / 评分」只给数据分析员。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(GovernanceTestFixtures.class)
@DisplayName("4.3.4 清洗规则执行（REQ-07 · AC-10）")
class CleaningRuleControllerTest {

    private static final String ANALYST_ID = "7";
    private static final String ANALYST_ROLES = "DATA_ANALYST";
    private static final String ANALYST_SCOPE = "GRANTED";

    /** 三行数据，第 1、3 行命中的条件 `workCity = '南京'`。 */
    private static final String ROWS = """
            {"rows":[
              {"workCity":"南京","headcount":"3"},
              {"workCity":"苏州市","headcount":"5"},
              {"workCity":"南京","headcount":null}
            ]}
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemoryCleaningRuleRepository rules;

    @Autowired
    private InMemoryDqIssueRepository issues;

    @BeforeEach
    void setUp() {
        rules.clear();
        issues.clear();
    }

    @Test
    @DisplayName("执行：返回命中数、变化数与逐行 diff，且命中落台账")
    void executesAndReportsHits() throws Exception {
        rules.insert(rule(1L, "城市名标准化", RuleType.CLEANING, "workCity",
                "workCity = '南京'", RuleAction.REPLACE, "南京市", true));

        mockMvc.perform(post("/api/v1/governance/cleaning-rules/1/execute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ROWS)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.ruleId").value("1"))
                .andExpect(jsonPath("$.data.hitCount").value(2))
                .andExpect(jsonPath("$.data.changedCount").value(2))
                .andExpect(jsonPath("$.data.diffs.length()").value(2))
                // 行号是回退时对齐用的下标，不是「第几条命中」
                .andExpect(jsonPath("$.data.diffs[0].rowIndex").value(0))
                .andExpect(jsonPath("$.data.diffs[0].field").value("workCity"))
                .andExpect(jsonPath("$.data.diffs[0].before").value("南京"))
                .andExpect(jsonPath("$.data.diffs[0].after").value("南京市"))
                .andExpect(jsonPath("$.data.diffs[0].changed").value(true))
                .andExpect(jsonPath("$.data.diffs[1].rowIndex").value(2));

        // AC-10「命中数可查」：台账里按 rule_id 计数必须等于接口回的命中数
        assertThat(issues.countByRule(1L)).isEqualTo(2);
    }

    @Test
    @DisplayName("执行：标记类动作命中但不改值，两个数不相等")
    void distinguishesMarkFromChange() throws Exception {
        rules.insert(rule(2L, "可疑城市标记", RuleType.CLEANING, "workCity",
                "workCity = '南京'", RuleAction.MARK, null, true));

        mockMvc.perform(post("/api/v1/governance/cleaning-rules/2/execute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ROWS)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hitCount").value(2))
                .andExpect(jsonPath("$.data.changedCount").value(0));
    }

    @Test
    @DisplayName("执行：空数据行返回 0 命中，不报错")
    void acceptsEmptyRows() throws Exception {
        rules.insert(rule(3L, "城市名标准化", RuleType.CLEANING, "workCity",
                "workCity = '南京'", RuleAction.REPLACE, "南京市", true));

        mockMvc.perform(post("/api/v1/governance/cleaning-rules/3/execute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rows\":[]}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hitCount").value(0));
    }

    @Test
    @DisplayName("拒绝：停用规则 40901、检测类规则 40001、留痕字段 40001、缺 rows 40001")
    void rejectsInvalidRules() throws Exception {
        rules.insert(rule(4L, "已停用规则", RuleType.CLEANING, "workCity",
                "workCity = '南京'", RuleAction.REPLACE, "南京市", false));
        rules.insert(rule(5L, "异常检测·薪资倒挂", RuleType.ABNORMAL, "salaryMin",
                "salaryMin IS NULL", RuleAction.MARK, null, true));
        rules.insert(rule(6L, "改写原始链接", RuleType.CLEANING, "sourceUrl",
                "sourceUrl = 'x'", RuleAction.REPLACE, "y", true));

        mockMvc.perform(post("/api/v1/governance/cleaning-rules/4/execute")
                        .contentType(MediaType.APPLICATION_JSON).content(ROWS)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40901));

        mockMvc.perform(post("/api/v1/governance/cleaning-rules/5/execute")
                        .contentType(MediaType.APPLICATION_JSON).content(ROWS)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(post("/api/v1/governance/cleaning-rules/6/execute")
                        .contentType(MediaType.APPLICATION_JSON).content(ROWS)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(containsString("留痕字段")));

        mockMvc.perform(post("/api/v1/governance/cleaning-rules/1/execute")
                        .contentType(MediaType.APPLICATION_JSON).content("{}")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("权限：教师不可执行清洗 40301（该行只有数据分析员为 ●）")
    void rejectsNonAnalyst() throws Exception {
        rules.insert(rule(1L, "城市名标准化", RuleType.CLEANING, "workCity",
                "workCity = '南京'", RuleAction.REPLACE, "南京市", true));

        mockMvc.perform(post("/api/v1/governance/cleaning-rules/1/execute")
                        .contentType(MediaType.APPLICATION_JSON).content(ROWS)
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    private static CleaningRule rule(long id, String name, RuleType type, String field,
                                     String condition, RuleAction action, String replacement,
                                     boolean enabled) {
        return new CleaningRule(id, name, type, "job_post", field, condition, action,
                replacement, enabled, 1L);
    }
}
