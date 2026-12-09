package com.njuit.ti.analysis.interfaces;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 未配置态（REQ-47、AC-67；D-39 v3.0 的「不编造默认值」）。
 *
 * <p><b>为什么要单独一个上下文。</b>v0.23 起配置页读的是<b>三源合并</b>结果
 * （环境变量 &gt; 数据库 &gt; 内置默认）。在 {@code AiConfigControllerTest} 里
 * {@code ti.llm.*} 是显式给定的，按优先级环境变量永远最高——想在那里模拟「未配置」，
 * 只能改 {@code LlmProperties}，而它已经排在环境变量之后，改了也没用
 * （实测：把三个字段置空后 {@code configured} 仍是 {@code true}，这条断言因此失败）。
 * 「未配置」必须在一个 {@code ti.llm.*} 本身为空、且没有数据库的上下文里才成立。
 *
 * <p>没有被这一态掩盖的是「不编造默认值」：未配置时 {@code model} / {@code baseUrl}
 * 必须是空串，而不是某个"大概能用"的模型名——后者会让故障以 404 或答非所问的形式
 * 出现在业务侧，排查时根本想不到是配置项默认值。
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
        "ti.llm.base-url=",
        "ti.llm.model=",
        "ti.llm.api-key="
})
@AutoConfigureMockMvc
@Import(AnalysisTestFixtures.class)
@ActiveProfiles("test")
@DisplayName("未配置态：configured/usable 双 false 且不编造默认值（D-39 v3.0）")
class AiConfigUnconfiguredControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("未配置：configured/usable 双 false，model 与 baseUrl 原样为空")
    void unconfiguredIsExplicit() throws Exception {
        mockMvc.perform(get("/api/v1/analysis/ai-config")
                        .header("X-User-Id", "1")
                        .header("X-User-Roles", "SYS_ADMIN")
                        .header("X-User-Data-Scope", "ALL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.configured").value(false))
                .andExpect(jsonPath("$.data.usable").value(false))
                .andExpect(jsonPath("$.data.model").value(""))
                .andExpect(jsonPath("$.data.baseUrl").value(""))
                .andExpect(jsonPath("$.data.apiKeyMasked").value(""))
                .andExpect(jsonPath("$.data.sources.model").value("未配置"))
                .andExpect(jsonPath("$.data.sources.baseUrl").value("未配置"));
    }
}
