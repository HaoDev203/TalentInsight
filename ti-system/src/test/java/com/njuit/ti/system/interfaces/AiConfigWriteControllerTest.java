package com.njuit.ti.system.interfaces;

import com.njuit.ti.system.application.AiConfigWriter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * tasks 4.4.17：配置写入接口的权限面（spec REQ-47/49、AC-69）。
 *
 * <p>写入服务用替身顶替（真实写入路径由 `AiConfigWriterTest` 用 Mockito 逐条验），
 * 这里只回答一个问题：<b>谁能进这扇门</b>。
 *
 * <p><b>五个非管理员角色逐一断言</b>——只测一个等于只关一扇门，其余四扇仍开着。
 * 这条判据在本项目已经踩过一次（Phase 4 的权限矩阵用例曾只测教师）。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import({SystemTestFixtures.class, AiConfigWriteControllerTest.StubWriter.class})
@DisplayName("4.4.17 模型配置写入权限（AC-69）")
class AiConfigWriteControllerTest {

    private static final String PATH = "/api/v1/system/ai-config";

    private static final String BODY = """
            {"baseUrl":"http://llm.local/v1/chat/completions","model":"deepseek-chat",
             "apiKey":"sk-live-9f3a7c1d2e","enabled":true,"timeoutMs":5000}
            """;

    @TestConfiguration
    static class StubWriter {
        @Bean
        AiConfigWriter aiConfigWriter() {
            AiConfigWriter writer = Mockito.mock(AiConfigWriter.class);
            when(writer.save(any(), anyLong(), anyString()))
                    .thenReturn(List.of("ai.llm.base_url", "ai.llm.model", "ai.llm.api_key_enc"));
            return writer;
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AiConfigWriter writer;

    @Test
    @DisplayName("系统管理员保存成功：返回 saved 与生效延迟，响应体不含请求里的密钥")
    void adminCanSave() throws Exception {
        mockMvc.perform(put(PATH)
                        .header("X-User-Id", "1")
                        .header("X-User-Roles", "SYS_ADMIN")
                        .header("X-User-Data-Scope", "ALL")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.saved").value(true))
                .andExpect(jsonPath("$.data.effectiveAfterSeconds").value(30))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("sk-live"))));

        verify(writer).save(any(), anyLong(), anyString());
    }

    @Test
    @DisplayName("五个非管理员角色逐一 40301（只测一个等于只关一扇门）")
    void rejectsEveryNonAdminRole() throws Exception {
        String[][] others = {
                {"2", "SEC_ADMIN", "ALL"},
                {"8", "AUDITOR", "LOG_READONLY"},
                {"3", "MAJOR_LEADER", "ALL"},
                {"4", "TEACHER", "GRANTED"},
                {"7", "DATA_ANALYST", "GRANTED"},
        };
        for (String[] role : others) {
            mockMvc.perform(put(PATH)
                            .header("X-User-Id", role[0])
                            .header("X-User-Roles", role[1])
                            .header("X-User-Data-Scope", role[2])
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(BODY))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(40301));
        }
    }

    @Test
    @DisplayName("未登录/无身份头：拒绝，不落到「默认管理员」")
    void rejectsAnonymous() throws Exception {
        mockMvc.perform(put(PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().is4xxClientError());
    }
}
