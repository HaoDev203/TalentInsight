package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.metric.PositionDetailRanker;
import com.njuit.ti.analysis.domain.repository.InMemoryMetricQueryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.test.context.ActiveProfiles;

/**
 * tasks 4.4.3 / 4.4.4：多维查询、区域下钻、趋势（SCN-03、REQ-10~13、AC-13/14/16/17/56）。
 *
 * <p>三条判据的落点：
 * <ol>
 *   <li><b>五维组合</b>——任取 4 组组合，逐组断言 `activeDimensions` **并且**回读
 *       `repository.lastFilter()`。只看 `activeDimensions` 不够：它是服务层按 filter
 *       反推出来的，若接口层把参数丢了，服务层会诚实地回显「没设」，用例却仍会通过；
 *       回读 filter 才证明「参数真的下推到端口」。</li>
 *   <li><b>下钻合计一致/不一致</b>——一致时 `warnings` 是空数组（不是字段缺失），
 *       不一致时数组里有一条带差额的告警，且**不改动任何数字**（不摊派）。</li>
 *   <li><b>粒度正确</b>——季度按天（Q1 2026 = 31+28+31 = 90 点）、年度按月（12 点）；
 *       粒度缺参 40001，不猜默认值。</li>
 * </ol>
 *
 * <p>另加：无数据整段空数组 + 文案（AC-17，禁止返回一串 0）与矩阵三角色。
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(AnalysisTestFixtures.class)
@DisplayName("4.4.3/4.4.4 多维查询 · 下钻 · 趋势（REQ-10~13）")
@ActiveProfiles("test")
class QueryControllerTest {

    private static final String ANALYST_ID = "7";
    private static final String ANALYST_ROLES = "DATA_ANALYST";
    private static final String ANALYST_SCOPE = "GRANTED";
    private static final String WINDOW = "from=2026-01&to=2026-03";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemoryMetricQueryRepository repository;

    @BeforeEach
    void reset() {
        repository.reset();
    }

    // --- 4.4.3 汇总：五维组合 ---

    @Test
    @DisplayName("汇总：只给时间窗 → 仅「时间」维度生效")
    void summaryWithTimeOnly() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/query/summary?" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.activeDimensions.length()").value(1))
                .andExpect(jsonPath("$.data.activeDimensions[0]").value("时间"));

        assertThat(repository.lastFilter().province()).isNull();
        assertThat(repository.lastFilter().city()).isNull();
        assertThat(repository.lastFilter().enterpriseId()).isNull();
    }

    @Test
    @DisplayName("汇总：时间 + 区域（省）→ 区域维度进 filter 的 province，不进 city")
    void summaryWithProvince() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/query/summary?region=江苏&" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeDimensions.length()").value(2))
                .andExpect(jsonPath("$.data.activeDimensions[1]").value("区域"));

        // 「省 / 市」的拆分必须在服务端判一次：region=江苏 落到 province，不能落到 city
        assertThat(repository.lastFilter().province()).isEqualTo("江苏");
        assertThat(repository.lastFilter().city()).isNull();
    }

    @Test
    @DisplayName("汇总：时间 + 区域（市）+ 企业 + 岗位 → 四维组合，市名不命中省名")
    void summaryWithCityEnterpriseAndPosition() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/query/summary?region=南京&enterpriseId=5&positionId=3&" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeDimensions.length()").value(4))
                .andExpect(jsonPath("$.data.activeDimensions[3]").value("岗位"));

        assertThat(repository.lastFilter().city()).isEqualTo("南京");
        assertThat(repository.lastFilter().province()).isNull();
        assertThat(repository.lastFilter().enterpriseId()).isEqualTo(5L);
        assertThat(repository.lastFilter().stdPositionId()).isEqualTo(3L);
    }

    @Test
    @DisplayName("汇总：时间 + 技能 → 技能维度生效，明细按 topN 截断")
    void summaryWithSkillTag() throws Exception {
        repository.withPositionDetails(List.of(
                new PositionDetailRanker.PositionDetail("Java 开发工程师", 12, 20.0, null, List.of("Java")),
                new PositionDetailRanker.PositionDetail("前端开发工程师", 8, null, "基数为0", List.of("Vue"))));

        mockMvc.perform(get("/api/v1/analysis/query/summary?tagId=9&topN=1&" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeDimensions.length()").value(2))
                .andExpect(jsonPath("$.data.activeDimensions[1]").value("技能"))
                .andExpect(jsonPath("$.data.ranking.length()").value(1))
                .andExpect(jsonPath("$.data.ranking[0].positionName").value("Java 开发工程师"))
                .andExpect(jsonPath("$.data.positionCount.value").value(0.0));

        assertThat(repository.lastFilter().skillTagId()).isEqualTo(9L);
    }

    @Test
    @DisplayName("汇总：缺时间窗 40001；topN 非正 40001")
    void summaryRejectsBadParams() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/query/summary?from=2026-01")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(get("/api/v1/analysis/query/summary?topN=0&" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    // --- 4.4.3 下钻：合计比对与告警字段 ---

    @Test
    @DisplayName("下钻：各市合计 ≠ 省级值 → warnings 非空且带差额，数字原样不摊派")
    void drilldownWarnsWhenSumDiffers() throws Exception {
        repository.withPositions(new MetricCalculator.PositionCounts(30, 20, 25))
                .withCityCounts(List.of(new MetricCalculator.CityCount("南京", 10),
                        new MetricCalculator.CityCount("苏州", 15)));

        mockMvc.perform(get("/api/v1/analysis/query/regions/drilldown?region=江苏&" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.province").value("江苏"))
                .andExpect(jsonPath("$.data.provinceTotal").value(30))
                .andExpect(jsonPath("$.data.cities.length()").value(2))
                .andExpect(jsonPath("$.data.cities[0].count").value(10))
                .andExpect(jsonPath("$.data.warnings.length()").value(1))
                .andExpect(jsonPath("$.data.warnings[0]").value(containsString("差额 5")))
                .andExpect(jsonPath("$.data.singleNode").value(false));
    }

    @Test
    @DisplayName("下钻：合计一致 → warnings 为空数组（不是字段缺失）")
    void drilldownHasNoWarningWhenConsistent() throws Exception {
        repository.withPositions(new MetricCalculator.PositionCounts(30, 20, 25))
                .withCityCounts(List.of(new MetricCalculator.CityCount("南京", 10),
                        new MetricCalculator.CityCount("苏州", 20)));

        mockMvc.perform(get("/api/v1/analysis/query/regions/drilldown?region=江苏&" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.warnings").isArray())
                .andExpect(jsonPath("$.data.warnings.length()").value(0));
    }

    @Test
    @DisplayName("下钻：未给省（缺参 / 只给市名）→ 40001，不当成「不筛区域」")
    void drilldownRequiresProvince() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/query/regions/drilldown?" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(get("/api/v1/analysis/query/regions/drilldown?region=南京&" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("下钻：直辖市单节点（省级即市级，不硬造两层）")
    void drilldownMunicipalityIsSingleNode() throws Exception {
        repository.withPositions(new MetricCalculator.PositionCounts(18, 12, 15));

        mockMvc.perform(get("/api/v1/analysis/query/regions/drilldown?region=上海&" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.singleNode").value(true))
                .andExpect(jsonPath("$.data.cities.length()").value(1))
                .andExpect(jsonPath("$.data.cities[0].city").value("上海"))
                .andExpect(jsonPath("$.data.warnings.length()").value(0));
    }

    // --- 4.4.3 趋势：粒度 ---

    @Test
    @DisplayName("趋势：季度粒度按天展开（Q1 2026 = 90 点），命中日给真实值")
    void trendsQuarterlyExpandsByDay() throws Exception {
        repository.withDayCount(LocalDate.of(2026, 1, 5), 3);

        mockMvc.perform(get("/api/v1/analysis/trends?granularity=季度&anchor=2026-02&" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.granularity").value("季度"))
                .andExpect(jsonPath("$.data.metricCode").value("MET-01"))
                // 2026 不是闰年：31 + 28 + 31 = 90；少了或多了都说明月份天数被写死成 30/31
                .andExpect(jsonPath("$.data.points.length()").value(90))
                .andExpect(jsonPath("$.data.points[4].period").value("2026-01-05"))
                .andExpect(jsonPath("$.data.points[4].value").value(3.0))
                // 无匹配时才有文案；有数据时为 null（Jackson 保留 null 字段，不剔除）
                .andExpect(jsonPath("$.data.message").value(nullValue()));
    }

    @Test
    @DisplayName("趋势：年度粒度按月展开（12 点），某月为 0 仍是真实的 0")
    void trendsYearlyExpandsByMonth() throws Exception {
        repository.withPositionsFor(MonthPeriod.of(2026, 3),
                new MetricCalculator.PositionCounts(7, 4, 5));

        mockMvc.perform(get("/api/v1/analysis/trends?granularity=年度&anchor=2026-01&from=2026-01&to=2026-12")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.points.length()").value(12))
                .andExpect(jsonPath("$.data.points[2].period").value("2026-03"))
                .andExpect(jsonPath("$.data.points[2].value").value(7.0))
                .andExpect(jsonPath("$.data.points[0].value").value(0.0));
    }

    @Test
    @DisplayName("趋势：整段无可匹配数据 → points 为空数组 + 文案（AC-17，禁止一串 0）")
    void trendsWithoutDataReturnsEmptyAndMessage() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/trends?granularity=年度&anchor=2026-01&from=2026-01&to=2026-12")
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.points.length()").value(0))
                .andExpect(jsonPath("$.data.message").value("无符合条件数据"));
    }

    @Test
    @DisplayName("趋势：粒度必填且只认两个值；未知粒度 40001")
    void trendsRequiresValidGranularity() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/trends?" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(get("/api/v1/analysis/trends?granularity=月度&" + WINDOW)
                        .header("X-User-Id", ANALYST_ID)
                        .header("X-User-Roles", ANALYST_ROLES)
                        .header("X-User-Data-Scope", ANALYST_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("权限：教师可读三个端点（仅聚合），安全管理员不可读业务数据，超管放行（D-37）")
    void enforcesMatrixRoles() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/query/summary?" + WINDOW)
                        .header("X-User-Id", "9")
                        .header("X-User-Roles", "TEACHER")
                        .header("X-User-Data-Scope", "CAMPUS_DETAIL_OUTSIDE_AGGREGATE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeDimensions[0]").value(notNullValue()));

        // 反例改用 SEC_ADMIN：D-37 之后 SYS_ADMIN 一律放行，再拿它当反例就验不到闸门
        mockMvc.perform(get("/api/v1/analysis/query/summary?" + WINDOW)
                        .header("X-User-Id", "2")
                        .header("X-User-Roles", "SEC_ADMIN")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));

        mockMvc.perform(get("/api/v1/analysis/query/summary?" + WINDOW)
                        .header("X-User-Id", "1")
                        .header("X-User-Roles", "SYS_ADMIN")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isOk());
    }
}
