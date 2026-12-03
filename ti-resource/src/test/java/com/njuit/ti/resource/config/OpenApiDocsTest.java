package com.njuit.ti.resource.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.njuit.ti.resource.interfaces.ResourceTestFixtures;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * tasks 4.8.2：OpenAPI 文档（plan 6.2、6.4）。
 *
 * <p>判据原文是「启动后访问 <code>/v3/api-docs</code>」「六个服务分组独立」「示例值与 AC 一致」。
 * 本类用 MockMvc 打文档端点，等价于启动后访问，但不需要 Nacos 与 MySQL——
 * 顺带把「springdoc 2.8.13 与 Boot 3.5 是否真的兼容」这件事钉住：版本不匹配时
 * <code>/v3/api-docs</code> 会 500 而不是 200，且报错发生在运行期、编译期无感。
 *
 * <p>只测 <b>resource</b> 一个服务是有意的：六份 {@code OpenApiConfig} 由同一模板生成、
 * 差异只有字符串常量，逐个再跑一遍六次上下文启动换不来新的信息；此处验的是
 * 「配置形状对 + 版本链路通」，其余五个服务的 pom 与模板一致性由
 * {@code OpenApiConfigConsistencyTest}（ti-arch-test）静态比对。
 *
 * <p><b>不断言 <code>/v3/api-docs</code>（无分组）</b>：那是 springdoc 的默认文档，
 * 它会带出本服务的全部路径（含 actuator），与「按服务分组」无关；要证明分组生效，
 * 断的是分组端点里的 paths。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(ResourceTestFixtures.class)
@DisplayName("4.8.2 OpenAPI 文档：分组 / JWT 方案 / AC 示例值")
class OpenApiDocsTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("分组端点 200，标题与版本来自 OpenApiConfig 常量")
    void servesGroupedApiDocs() throws Exception {
        mockMvc.perform(get("/v3/api-docs/" + OpenApiConfig.GROUP))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("TalentInsight 资源服务"))
                .andExpect(jsonPath("$.info.version").value(OpenApiConfig.API_VERSION));
    }

    @Test
    @DisplayName("JWT 安全方案名为 bearerAuth、类型 http+bearer，且作为全局要求生效")
    void declaresJwtSecurityScheme() throws Exception {
        mockMvc.perform(get("/v3/api-docs/" + OpenApiConfig.GROUP))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes." + OpenApiConfig.BEARER + ".type").value("http"))
                .andExpect(jsonPath("$.components.securitySchemes." + OpenApiConfig.BEARER + ".scheme").value("bearer"))
                .andExpect(jsonPath("$.components.securitySchemes." + OpenApiConfig.BEARER + ".bearerFormat").value("JWT"))
                .andExpect(jsonPath("$.security[0]." + OpenApiConfig.BEARER).exists());
    }

    @Test
    @DisplayName("分组只放本域路径：/api/v1/resource/** 在，actuator 与别的域不在")
    void groupFiltersPaths() throws Exception {
        mockMvc.perform(get("/v3/api-docs/" + OpenApiConfig.GROUP))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/resource/courses']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/resource/coverage']").exists())
                .andExpect(jsonPath("$.paths['/actuator/health']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/v1/system/users']").doesNotExist());
    }

    @Test
    @DisplayName("示例值来自 AC-61（118/120 → 98.3），不是随机占位")
    void carriesAcceptanceExamples() throws Exception {
        mockMvc.perform(get("/v3/api-docs/" + OpenApiConfig.GROUP))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.schemas.CoverageVO.properties.rate.example").value("98.3"))
                .andExpect(jsonPath("$.components.schemas.CoverageVO.properties.covered.example").value("118"))
                .andExpect(jsonPath("$.components.schemas.CoverageVO.properties.total.example").value("120"));
    }

    @Test
    @DisplayName("统一响应信封出现在文档里：schemas 里有 ApiResponse*，且带 traceId")
    void documentsResponseEnvelope() throws Exception {
        JsonNode schemas = readDoc().path("components").path("schemas");
        List<String> names = new ArrayList<>();
        schemas.fieldNames().forEachRemaining(names::add);
        // 泛型实例化的 schema 名带类型后缀（ApiResponseCoursePageVO 之类），故按前缀找，
        // 不钉死具体是哪一个——钉死了以后新增一个泛型端点这条就假红
        assertThat(names)
                .as("文档里的 schema 名：%s", names)
                .anyMatch(n -> n.startsWith("ApiResponse"));
        assertThat(schemas.toString()).contains("traceId");
    }

    @Test
    @DisplayName("文档端点不要求身份头：Swagger UI 打开时还没登录")
    void docsEndpointNeedsNoAuthHeader() throws Exception {
        // 不带 X-User-* 头也要 200；若这里变成 40301，Swagger UI 会连文档都加载不出来
        mockMvc.perform(get("/v3/api-docs/" + OpenApiConfig.GROUP))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value(containsString("TalentInsight")))
                .andExpect(jsonPath("$.info.title").value(not(containsString("采集"))));
    }

    // --- 夹具 ---

    /** 取本服务的分组文档。每次重新请求而不缓存：Caffeine 缓存之外还有 springdoc 自身的
     *  OpenAPI 实例复用，跨用例共享一个 JsonNode 会让「用例之间互相污染」难以定位。 */
    private JsonNode readDoc() throws Exception {
        String body = mockMvc.perform(get("/v3/api-docs/" + OpenApiConfig.GROUP))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return new ObjectMapper().readTree(body);
    }
}
