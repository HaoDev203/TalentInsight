package com.njuit.ti.common.web;

import com.njuit.ti.common.exception.BusinessException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * tasks 1.2.4：统一响应与异常映射。
 *
 * <p>同时承担 1.2.1（{@code ApiResponse} 四字段）、1.2.2（六码齐全）、1.2.3（{@code BusinessException}
 * 必须携带非空 {@code ErrorCode}）的验收断言——三条任务的「验证」栏均指向本用例。
 *
 * <p>HTTP 状态与业务码的关系以 plan 6.1「禁止」栏与 6.2「异常状态码」列为准：
 * <b>业务失败用对应的 4xx/5xx，不用 HTTP 200 包业务失败</b>；具体语义由响应体 {@code code} 表达。
 */
@DisplayName("1.2 公共能力 · 统一响应与异常映射")
class GlobalExceptionHandlerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ProbeController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("1.2.2 错误码表恰为 plan 6.1 定义的六项，无第七个自造码")
    void errorCodeTableMatchesPlan() {
        assertThat(Arrays.stream(ErrorCode.values()).map(ErrorCode::code))
                .containsExactlyInAnyOrder(0, 40001, 40301, 40401, 40901, 50000);
    }

    @Test
    @DisplayName("1.2.3 BusinessException 不接受 null ErrorCode——错误码是失败语义的唯一来源")
    void businessExceptionRejectsNullErrorCode() {
        assertThatThrownBy(() -> new BusinessException(null, "无码异常"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("ErrorCode");
    }

    @Test
    @DisplayName("1.2.4 业务异常 → 对应 4xx + 业务码 + 非空 traceId，且不泄露堆栈")
    void businessExceptionMapsToCodeAndStatus() throws Exception {
        mockMvc.perform(get("/probe/business"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40901))
                .andExpect(jsonPath("$.message").value("该数据已归一"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    @DisplayName("1.2.4 参数校验失败 → 400/40001，并逐字段列出字段名")
    void validationFailureListsFieldNames() throws Exception {
        mockMvc.perform(post("/probe/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"age\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("name")))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("age")))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[*].field")
                        .value(org.hamcrest.Matchers.containsInAnyOrder("name", "age")));
    }

    @Test
    @DisplayName("1.2.4 未知异常 → 500/50000，响应体不含堆栈或异常类名")
    void unknownExceptionHidesStackTrace() throws Exception {
        String body = mockMvc.perform(get("/probe/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(50000))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        assertThat(body)
                .doesNotContain("java.lang.")
                .doesNotContain("IllegalStateException")
                .doesNotContain("at com.njuit")
                .doesNotContain("password=");
    }

    @Test
    @DisplayName("1.2.4 Spring MVC 自身的 404（未匹配路径）不被兜底吞成 500")
    void unmappedResourceKeeps404() throws Exception {
        mockMvc.perform(get("/probe/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40401));
    }

    // ---- 测试夹具：只为触发各类异常，不承载任何业务语义 ----

    @RestController
    @RequestMapping("/probe")
    static class ProbeController {

        @GetMapping("/business")
        ApiResponse<Void> business() {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "该数据已归一");
        }

        @GetMapping("/boom")
        ApiResponse<Void> boom() {
            // 故意把敏感串塞进异常消息，用来证明它不会出现在响应体里
            throw new IllegalStateException("boom password=123456");
        }

        @GetMapping("/missing")
        ApiResponse<Void> missing() throws NoResourceFoundException {
            throw new NoResourceFoundException(HttpMethod.GET, "/probe/missing");
        }

        @PostMapping("/validate")
        ApiResponse<Void> validate(@Valid @RequestBody Form form) {
            return ApiResponse.ok();
        }
    }

    static class Form {
        @NotBlank(message = "名称不能为空")
        private String name;

        @Min(value = 1, message = "年龄必须大于 0")
        private int age;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public int getAge() {
            return age;
        }

        public void setAge(int age) {
            this.age = age;
        }
    }
}
