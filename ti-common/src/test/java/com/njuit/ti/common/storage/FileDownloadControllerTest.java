package com.njuit.ti.common.storage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Path;
import java.time.Duration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 5.4.3 精简验证：无令牌 / 过期 / 有效三种下载行为（AC-30）。
 * standalone MockMvc，不启 Spring 上下文、不连库。
 */
@DisplayName("5.4.3 短时令牌下载端点")
class FileDownloadControllerTest {

    @TempDir
    Path root;

    private static MockMvc mvc(LocalFileStorage storage, DownloadTokenService tokens) {
        FileDownloadController controller = new FileDownloadController(tokens, storage);
        return MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new com.njuit.ti.common.web.GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("有效令牌返回文件字节；无令牌与过期均 40301")
    void downloadRejectsMissingAndExpiredTokens() throws Exception {
        DownloadTokenService tokens = new DownloadTokenService();
        LocalFileStorage storage = new LocalFileStorage(root, tokens);
        String relative = storage.store("模板.xlsx", "abc123".getBytes());
        String token = storage.issueDownloadTicket(relative, Duration.ofMinutes(5)).token();
        MockMvc mvc = mvc(storage, tokens);

        mvc.perform(get("/api/v1/files/" + token))
                .andExpect(status().isOk())
                .andExpect(content().bytes("abc123".getBytes()));
        mvc.perform(get("/api/v1/files/"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
        mvc.perform(get("/api/v1/files/tampered-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }
}
