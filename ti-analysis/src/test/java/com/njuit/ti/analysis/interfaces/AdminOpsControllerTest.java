package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.repository.InMemoryMonthlyDemandRepository;
import com.njuit.ti.analysis.domain.repository.InMemoryMonthlyDemandSource;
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
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.test.context.ActiveProfiles;

/**
 * tasks 4.4.9 / 4.4.10：重算触发与口径目录（SCN-03、REQ-10、AC-45、plan 6.2 / E-02、TR-07）。
 *
 * <p>三条判据的落点：
 * <ol>
 *   <li><b>区间倒置 → 40001</b>。这条必须由本层判：若放行，展开结果是空列表，重算变成 no-op，
 *       接口还会回一句「全部成功」——用户以为算过了，那是最坏的结果；</li>
 *   <li><b>非管理员 → 40301</b>。spec 4.4「参数配置 / 任务调度 / 备份恢复」行只有系统管理员 ●；</li>
 *   <li><b>目录恰 9 行</b>。判据原文写「10 行」，但 spec v2.0 删了 MET-05，留 10 行只能凭空造一个
 *       没有算法依据的指标（`MetricCatalog` 的注释与 `MetricControllerTest` 同一取舍）。</li>
 * </ol>
 *
 * <p>另加两条超出字面判据但必须有的：**部分月份失败仍返回 200**（TR-07 按月独立提交，
 * 用 5xx 会把「3 个月里 1 个月没算成」渲染成整页故障），以及**跨度上限 24 个月**
 * （防一次误点变成几百次「先删后插」）。
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(AnalysisTestFixtures.class)
@DisplayName("4.4.9/4.4.10 重算触发与口径目录（AC-45 · plan 6.2 · TR-07）")
@ActiveProfiles("test")
class AdminOpsControllerTest {

    private static final String ADMIN_ID = "1";
    private static final String ADMIN_ROLES = "SYS_ADMIN";
    private static final String ADMIN_SCOPE = "ALL";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemoryMonthlyDemandSource source;

    @Autowired
    private InMemoryMonthlyDemandRepository demandRepository;

    /** 上下文与端口替身在测试类之间共享，每个用例从「没取过数、没物化过」开始。 */
    @BeforeEach
    void reset() {
        source.clear();
        demandRepository.clear();
    }

    @Test
    @DisplayName("重算：区间展开为连续月份，逐月交给物化服务")
    void rebuildExpandsMonths() throws Exception {
        mockMvc.perform(post("/api/v1/analysis/monthly-demands:rebuild")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2026-01\",\"to\":\"2026-03\"}")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.months.length()").value(3))
                .andExpect(jsonPath("$.data.months[0].month").value("2026-01"))
                .andExpect(jsonPath("$.data.months[2].month").value("2026-03"))
                .andExpect(jsonPath("$.data.months[0].success").value(true))
                .andExpect(jsonPath("$.data.allSucceeded").value(true));

        // 走的是同一个 MonthlyDemandRebuildService（无第二条物化路径），故取数端口必然被逐月调用
        assertThat(source.loadedMonths()).containsExactly("2026-01", "2026-02", "2026-03");
        assertThat(demandRepository.monthCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("重算：区间倒置 40001，且不产生任何物化行")
    void rebuildRejectsInvertedRange() throws Exception {
        mockMvc.perform(post("/api/v1/analysis/monthly-demands:rebuild")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2026-06\",\"to\":\"2026-01\"}")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        assertThat(source.loadedMonths()).isEmpty();
    }

    @Test
    @DisplayName("重算：跨度超 24 个月 40001（防一次误点变成几百次先删后插）")
    void rebuildRejectsTooWideRange() throws Exception {
        mockMvc.perform(post("/api/v1/analysis/monthly-demands:rebuild")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2020-01\",\"to\":\"2026-12\"}")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("重算：缺 body / 缺月份 40001")
    void rebuildRequiresBody() throws Exception {
        mockMvc.perform(post("/api/v1/analysis/monthly-demands:rebuild")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(post("/api/v1/analysis/monthly-demands:rebuild")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2026-01\"}")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("重算：单月失败仍 HTTP 200，逐月标红（TR-07，不用 5xx 冒充系统故障）")
    void rebuildReportsPerMonthFailure() throws Exception {
        source.failOn(MonthPeriod.of(2026, 2));

        mockMvc.perform(post("/api/v1/analysis/monthly-demands:rebuild")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2026-01\",\"to\":\"2026-03\"}")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.allSucceeded").value(false))
                .andExpect(jsonPath("$.data.months[1].month").value("2026-02"))
                .andExpect(jsonPath("$.data.months[1].success").value(false))
                .andExpect(jsonPath("$.data.months[1].reason").value(notNullValue()))
                // 相邻月份不受牵连：按月独立提交
                .andExpect(jsonPath("$.data.months[0].success").value(true))
                .andExpect(jsonPath("$.data.months[2].success").value(true));
    }

    @Test
    @DisplayName("权限：数据分析员不可触发重算（该行只有系统管理员 ●）")
    void rebuildRejectsNonAdmin() throws Exception {
        mockMvc.perform(post("/api/v1/analysis/monthly-demands:rebuild")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2026-01\",\"to\":\"2026-03\"}")
                        .header("X-User-Id", "7")
                        .header("X-User-Roles", "DATA_ANALYST")
                        .header("X-User-Data-Scope", "GRANTED"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));

        assertThat(source.loadedMonths()).isEmpty();
    }

    // --- 口径目录 ---

    @Test
    @DisplayName("目录：9 行（MET-05 已删），版本与参数默认值可解释")
    void catalogHasNineEntries() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/metric-catalog")
                        .header("X-User-Id", "3")
                        .header("X-User-Roles", "AUDITOR")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(9))
                .andExpect(jsonPath("$.data[0].metricCode").value("MET-01"))
                .andExpect(jsonPath("$.data[0].name").value("去重后岗位数量"))
                .andExpect(jsonPath("$.data[0].version").value("v1"))
                .andExpect(jsonPath("$.data[0].params.length()").value(0))
                .andExpect(jsonPath("$.data[0].isConfirmed").value(true))
                // MET-07 是唯一带参数默认值的指标：三项权重来自 SkillHeatCalculator 的建议值
                .andExpect(jsonPath("$.data[5].metricCode").value("MET-07"))
                .andExpect(jsonPath("$.data[5].params.frequencyWeight").value("0.5"))
                .andExpect(jsonPath("$.data[5].params.salaryPremiumWeight").value("0.2"))
                .andExpect(jsonPath("$.data[5].params.growthWeight").value("0.3"))
                // 参数待定的四项（OI-14 / OI-10 / OI-11 / AS-05）标未确认
                .andExpect(jsonPath("$.data[1].isConfirmed").value(false))
                .andExpect(jsonPath("$.data[4].isConfirmed").value(false))
                .andExpect(jsonPath("$.data[5].isConfirmed").value(false))
                .andExpect(jsonPath("$.data[6].isConfirmed").value(false))
                .andExpect(jsonPath("$.data[7].isConfirmed").value(true));
    }

    @Test
    @DisplayName("目录：安全管理员不可读（该角色只管安全与审计策略，与口径无关）")
    void catalogRejectsSecurityAdmin() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/metric-catalog")
                        .header("X-User-Id", "2")
                        .header("X-User-Roles", "SECURITY_ADMIN")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }
}
