package com.njuit.ti.analysis.interfaces;

import com.njuit.ti.common.infra.llm.LlmProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.emptyOrNullString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * tasks 4.4.15 / 4.4.16：模型配置只读探针（spec D-39 v2.9、plan 6.2 的 `GET /analysis/ai-config`）。
 *
 * <p><b>为什么探针挂在 analysis 而不是 system</b>：{@code ti.llm.*} 是各进程各自绑定的
 * {@code @ConfigurationProperties}，只有挂在唯一真实调用方上，页面显示的才是「实际在用的值」；
 * 挂 system 会得到一份看起来配好了、而分析照样降级的副本——两份事实比没有页面更糟。
 *
 * <p><b>四条判据各自的失败模式</b>：
 * <ol>
 *   <li>四个非管理员角色逐一 40301（v3.22 删 SEC_ADMIN 后为四角色）——只测一个等于只关一扇门，其余三扇仍开着；</li>
 *   <li>响应体<b>不含</b>密钥原值——只断言「掩码字段存在」挡不住有人顺手多带一个明文字段；</li>
 *   <li>未配置时 {@code configured}/{@code usable} 双 false 且 {@code model}/{@code baseUrl}
 *       原样为空——补一个「大概能用」的默认模型名，故障会以 404 或答非所问的形式出现在业务侧；</li>
 *   <li>{@code clientKind} 反映容器里真实的客户端实现——`fake-llm` profile 下若仍报 `http`，
 *       页面上「已配置」就会误导人以为模型真的被调用过。</li>
 * </ol>
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
        "ti.llm.base-url=http://127.0.0.1:9/v1/chat/completions",
        "ti.llm.model=deepseek-chat",
        "ti.llm.api-key=sk-test-abcdef123456",
        "ti.llm.timeout-ms=1234",
        "ti.llm.max-retries=1",
        "ti.llm.circuit-threshold=3"
})
@AutoConfigureMockMvc
@Import(AnalysisTestFixtures.class)
@ActiveProfiles("test")
@DisplayName("4.4.15/4.4.16 模型配置只读探针（REQ-27 · D-39 v2.9 · plan 6.2）")
class AiConfigControllerTest {

    private static final String PATH = "/api/v1/analysis/ai-config";
    private static final String RAW_KEY = "sk-test-abcdef123456";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LlmProperties properties;

    private String savedBaseUrl;
    private String savedModel;
    private String savedApiKey;

    @BeforeEach
    void rememberConfiguration() {
        savedBaseUrl = properties.getBaseUrl();
        savedModel = properties.getModel();
        savedApiKey = properties.getApiKey();
    }

    @AfterEach
    void restoreConfiguration() {
        properties.setBaseUrl(savedBaseUrl);
        properties.setModel(savedModel);
        properties.setApiKey(savedApiKey);
    }

    @Test
    @DisplayName("系统管理员读到模型名 / 地址 / 掩码密钥 / 阈值，密钥只回显尾号")
    void adminReadsMaskedConfiguration() throws Exception {
        mockMvc.perform(asAdmin(get(PATH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.model").value("deepseek-chat"))
                .andExpect(jsonPath("$.data.baseUrl").value("http://127.0.0.1:9/v1/chat/completions"))
                .andExpect(jsonPath("$.data.apiKeyMasked").value("****3456"))
                .andExpect(jsonPath("$.data.configured").value(true))
                .andExpect(jsonPath("$.data.usable").value(true))
                .andExpect(jsonPath("$.data.timeoutMs").value(1234))
                .andExpect(jsonPath("$.data.maxRetries").value(1))
                .andExpect(jsonPath("$.data.circuitThreshold").value(3))
                .andExpect(jsonPath("$.data.usageNote", not(emptyOrNullString())));
    }

    @Test
    @DisplayName("响应体任何位置都不出现密钥原值（只允许尾号掩码）")
    void neverExposesRawKey() throws Exception {
        String body = mockMvc.perform(asAdmin(get(PATH)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(RAW_KEY);
        assertThat(body).doesNotContain("abcdef");
    }

    @Test
    @DisplayName("权限：四个非管理员角色逐一 40301（矩阵该行只有系统管理员；v3.22 删 SEC_ADMIN 后为四角色）")
    void rejectsEveryNonAdminRole() throws Exception {
        String[][] others = {
                {"8", "AUDITOR", "LOG_READONLY"},
                {"3", "MAJOR_LEADER", "ALL"},
                {"4", "TEACHER", "GRANTED"},
                {"7", "DATA_ANALYST", "GRANTED"},
        };
        for (String[] role : others) {
            mockMvc.perform(get(PATH)
                            .header("X-User-Id", role[0])
                            .header("X-User-Roles", role[1])
                            .header("X-User-Data-Scope", role[2]))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(40301));
        }
    }

    @Test
    @DisplayName("环境变量已固定：来源标「环境变量」，且改 LlmProperties 不影响回显（这正是热加载的合并语义）")
    void envPinnedWinsOverBoundProperties() throws Exception {
        // v0.23 起读的是 DbLlmConfigSource 的合并结果，而不是进程绑定的 LlmProperties。
        // 「未配置」这一态已迁到 AiConfigUnconfiguredControllerTest（那里的 ti.llm.* 为空）；
        // 本上下文里 ti.llm.* 是显式给定的，按 D-39 v3.0 的三源优先级，环境变量就是最高优先级，
        // 因此运行时改 LlmProperties 不再影响页面——把它写在这里，是为了钉死「环境变量优先」。
        properties.setBaseUrl("");
        properties.setModel("");
        properties.setApiKey("");

        mockMvc.perform(asAdmin(get(PATH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.configured").value(true))
                .andExpect(jsonPath("$.data.model").value("deepseek-chat"))
                .andExpect(jsonPath("$.data.baseUrl").value("http://127.0.0.1:9/v1/chat/completions"))
                .andExpect(jsonPath("$.data.sources.model").value("环境变量"))
                .andExpect(jsonPath("$.data.sources.baseUrl").value("环境变量"))
                .andExpect(jsonPath("$.data.sources.apiKey").value("环境变量"))
                // 环境变量锁定了密钥 → 页面不给输入框（否则是反复保存一个改不动的值）
                .andExpect(jsonPath("$.data.keyWritable").value(false))
                // 有库源才有「N 秒生效」；无库的上下文给 0（页面据此不显示倒计时）
                .andExpect(jsonPath("$.data.effectiveAfterSeconds").value(0));
    }

    @Test
    @DisplayName("clientKind 反映真实客户端：测试夹具下为 Fake，不是 http")
    void clientKindReflectsRealClient() throws Exception {
        mockMvc.perform(asAdmin(get(PATH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.clientKind").value(containsString("Fake")))
                .andExpect(content().string(not(containsString("HttpLlmClient"))));
    }

    private static MockHttpServletRequestBuilder asAdmin(MockHttpServletRequestBuilder builder) {
        return builder.header("X-User-Id", "1")
                .header("X-User-Roles", "SYS_ADMIN")
                .header("X-User-Data-Scope", "ALL");
    }

    @Test
    @DisplayName("用量端点：四个非管理员角色逐一 40301（v3.22 起四角色）")
    void usageRejectsEveryNonAdminRole() throws Exception {
        String[][] others = {
                {"8", "AUDITOR", "LOG_READONLY"},
                {"3", "MAJOR_LEADER", "ALL"},
                {"4", "TEACHER", "GRANTED"},
                {"7", "DATA_ANALYST", "GRANTED"},
        };
        for (String[] role : others) {
            mockMvc.perform(get(PATH + "/usage")
                            .header("X-User-Id", role[0])
                            .header("X-User-Roles", role[1])
                            .header("X-User-Data-Scope", role[2]))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(40301));
        }
    }

    @Test
    @DisplayName("用量端点：无数据源时返回 hasData=false 空结构，不 500（看板挂了不该拖垮配置页）")
    void usageDegradesWithoutDataSource() throws Exception {
        mockMvc.perform(asAdmin(get(PATH + "/usage")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.hasData").value(false))
                .andExpect(jsonPath("$.data.totalCalls").value(0))
                .andExpect(jsonPath("$.data.byScene").isArray())
                .andExpect(jsonPath("$.data.byScene").isEmpty());
    }
}
