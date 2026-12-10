package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MetricCode;
import com.njuit.ti.analysis.domain.repository.InMemoryMetricQueryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.test.context.ActiveProfiles;

/**
 * tasks 4.4.1 / 4.4.2：看板指标（SCN-03、REQ-10/13、AC-45、BI-12、plan 6.2）。
 *
 * <p>四条判据钉在这里：
 * <ol>
 *   <li><b>时间窗必填</b>——缺 `from`/`to` 返回 40001，不退化成全量查询（AC-13）；</li>
 *   <li><b>编码不存在是 404</b>——`MET-05` 已随 spec v2.0 删除，查它是「没有这个资源」；</li>
 *   <li><b>不可计算显式</b>——`value=null` 且 `reason` 非空，禁止以 0 代填（BI-12）；</li>
 *   <li><b>批量一次取 9 项</b>——判据原文写「10 项」，但 spec v2.0 删了 MET-05（plan 6.2 亦写
 *       「一次请求取 9 项」），故 9 才是对的；真返 10 项就得凭空造一个指标。</li>
 * </ol>
 *
 * <p>另加两条：列表类指标（MET-07/09）在单项端点报 40001、在批量端点给「去哪里取」的原因，
 * 以及 spec 4.4 的三个可读角色（负责人 / 教师 / 数据分析员）与系统管理员被拒。
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(AnalysisTestFixtures.class)
@DisplayName("4.4.1/4.4.2 看板指标（REQ-10 · AC-45 · BI-12）")
@ActiveProfiles("test")
class MetricControllerTest {

    private static final String ANALYST_ID = "7";
    private static final String ANALYST_ROLES = "DATA_ANALYST";
    private static final String ANALYST_SCOPE = "GRANTED";

    private static final String WINDOW = "from=2026-01&to=2026-03";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemoryMetricQueryRepository repository;

    /**
     * 每个用例从「一条数据都没有」开始。
     *
     * <p>上下文在测试类之间被缓存复用，端口替身是单例：别的类塞过数据或注入过故障，
     * 本类的「默认 0」断言就会莫名其妙失败，而失败信息里看不出是谁动的手。
     */
    @BeforeEach
    void resetRepository() {
        repository.reset();
    }

    @Test
    @DisplayName("单项：时间窗缺失 40001，月份格式错 40001")
    void requiresTimeWindow() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/metrics/MET-01")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(get("/api/v1/analysis/metrics/MET-01?from=2026-1&to=2026-03")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("单项：编码不存在 404（MET-05 已随 spec v2.0 删除）")
    void unknownCodeIs404() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/metrics/MET-05?" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40401));
    }

    @Test
    @DisplayName("单项：正常返回 value + deltaType 中文码 + 口径版本")
    void singleMetricCarriesVersion() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/metrics/MET-01?" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.value").value(0.0))
                .andExpect(jsonPath("$.data.calculatorVersion").value("v1"));
    }

    @Test
    @DisplayName("单项：不可计算 → value 为 null 且带 reason（BI-12，禁止以 0 代填）")
    void uncomputableCarriesReason() throws Exception {
        // MET-03 是占比类：分子分母都为 0 时算不出比例，只能显式「不可计算」
        mockMvc.perform(get("/api/v1/analysis/metrics/MET-03?" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.value").value(nullValue()))
                .andExpect(jsonPath("$.data.reason").value(notNullValue()));
    }

    @Test
    @DisplayName("单项：列表类指标（MET-07）在单项端点 40001，不返回空值冒充")
    void listMetricRejectedOnSingleEndpoint() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/metrics/MET-07?" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("批量：缺省 9 项（不含已删的 MET-05），单项失败只降级该项")
    void batchDefaultsToNineAndDegrades() throws Exception {
        repository.withFailure(MetricCode.MET_02);

        mockMvc.perform(get("/api/v1/analysis/metrics/batch?" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.metrics.length()").value(9))
                .andExpect(jsonPath("$.data.metrics['MET-01'].value").value(0.0))
                // 取数失败的那项降级为「不可计算 + 原因」，其余 8 项照常返回
                .andExpect(jsonPath("$.data.metrics['MET-02'].value").value(nullValue()))
                .andExpect(jsonPath("$.data.metrics['MET-02'].reason").value(notNullValue()))
                // 列表类指标给出「去哪里取」，不悄悄省掉
                .andExpect(jsonPath("$.data.metrics['MET-07'].reason").value(
                        org.hamcrest.Matchers.containsString("列表类指标")));
    }

    @Test
    @DisplayName("批量：CSV 只取指定两项；未知编码 40001")
    void batchHonoursSubset() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/metrics/batch?metricCodes=MET-01,MET-03&" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.metrics.length()").value(2))
                .andExpect(jsonPath("$.data.metrics['MET-01']").exists());

        mockMvc.perform(get("/api/v1/analysis/metrics/batch?metricCodes=MET-99&" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("权限：教师可读（仅聚合），审计员不可读业务数据，超管放行（D-37）")
    void enforcesMatrixRoles() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/metrics/MET-01?" + WINDOW)
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"))
                .andExpect(status().isOk());

        // 「非分析角色被拒」改用 AUDITOR 证明。原用 SYS_ADMIN 是在 D-37 之前的口径：
        // 超管一律放行后，再拿它当反例，这条断言就只能靠删掉才绿。
        // v3.22 删 SEC_ADMIN 后，唯一「有账号、无业务权限」的角色就是审计员。
        mockMvc.perform(get("/api/v1/analysis/metrics/MET-01?" + WINDOW)
                        .header("X-User-Id", "8")
                        .header("X-User-Roles", "AUDITOR")
                        .header("X-User-Data-Scope", "LOG_READONLY"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));

        // 超管放行，且范围仍取令牌值（此处 ALL），不因身份被改写
        mockMvc.perform(get("/api/v1/analysis/metrics/MET-01?" + WINDOW)
                        .header("X-User-Id", "1")
                        .header("X-User-Roles", "SYS_ADMIN")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isOk());
    }

    /**
     * plan v0.68 / tasks 4.4.22：看板筛选栏补上企业 / 技能选项后立刻暴露的第二处欠账。
     *
     * <p>{@code batch} 原先只声明 {@code region} / {@code positionId}，前端也没传企业与技能。
     * Spring 对**未声明的 query 参数静默忽略**，于是「选了企业、六张卡还是全库数字」——
     * 接口 200、页面不报错，只有数字对不上，比空下拉更难发现。
     *
     * <p>断言的是「筛选对象带上了两个条件」，而不是数值随条件变化：这个替身**不解析筛选**
     * （见 {@code InMemoryMetricQueryRepository} 类注释），拿它的固定返回值反推筛选生效，
     * 等于让用例证明一个它没有实现的行为。真正的按维度取数在 SQL 侧，由 5.8 集成回归对拍。
     */
    @Test
    @DisplayName("batch 带 enterpriseId / tagId：条件透传，MET-04 / MET-10 显式不可计算")
    void carriesEnterpriseAndTagFilters() throws Exception {
        repository.withPositions(new MetricCalculator.PositionCounts(9, 0, 9));

        mockMvc.perform(get("/api/v1/analysis/metrics/batch?" + WINDOW + "&enterpriseId=4&tagId=39")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                // 有意义的指标照常出数
                .andExpect(jsonPath("$.data.metrics['MET-01'].value").value(9.0))
                // 两项全库口径指标：不用上一维度的旧数字冒充筛选结果
                .andExpect(jsonPath("$.data.metrics['MET-04'].value").value(nullValue()))
                .andExpect(jsonPath("$.data.metrics['MET-04'].reason").value(containsString("全库口径")))
                .andExpect(jsonPath("$.data.metrics['MET-10'].value").value(nullValue()))
                .andExpect(jsonPath("$.data.metrics['MET-10'].reason").value(containsString("全库口径")));

        assertThat(repository.lastFilter().enterpriseId()).isEqualTo(4L);
        assertThat(repository.lastFilter().skillTagId()).isEqualTo(39L);
    }

    /**
     * 单项端点也要接：一个端点筛了、另一个静默丢参数，是最坏的一种分叉——
     * 两个入口读同一份数据却给出不同结论，谁也不知道该信哪个。
     */
    @Test
    @DisplayName("单项端点同样接受 enterpriseId，与 batch 同一套筛选装配")
    void singleMetricCarriesEnterpriseFilter() throws Exception {
        repository.withPositions(new MetricCalculator.PositionCounts(9, 0, 9));

        mockMvc.perform(get("/api/v1/analysis/metrics/MET-01?" + WINDOW + "&enterpriseId=4")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.value").value(9.0));

        assertThat(repository.lastFilter().enterpriseId()).isEqualTo(4L);
    }
}
