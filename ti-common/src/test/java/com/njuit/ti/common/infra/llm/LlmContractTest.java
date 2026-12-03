package com.njuit.ti.common.infra.llm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 共享 LLM 契约的三态自检：不可用过空串伪装，成功结果不携带失败原因。 */
class LlmContractTest {

    @Test
    @DisplayName("成功结果带内容、不带 unavailable 标记")
    void successCarriesContent() {
        ExtractResult result = ExtractResult.ok("{\"items\":[]}");

        assertThat(result.isUnavailable()).isFalse();
        assertThat(result.content()).isEqualTo("{\"items\":[]}");
        assertThat(result.reason()).isNull();
    }

    @Test
    @DisplayName("不可用时内容为空、原因非空——不返回空串冒充「没有结果」")
    void unavailableHasReasonAndNoContent() {
        ExtractResult result = ExtractResult.unavailable("timeout:trace-1");

        assertThat(result.isUnavailable()).isTrue();
        assertThat(result.content()).isNull();
        assertThat(result.reason()).contains("trace-1");
    }

    @Test
    @DisplayName("不可用不允许无原因（否则线上无法区分超时与解析失败）")
    void unavailableRequiresReason() {
        assertThatThrownBy(() -> ExtractResult.unavailable("  "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("原因");
    }

    @Test
    @DisplayName("请求必须带模板号，版本写在模板号内（T-01@v1）")
    void requestRequiresTemplateId() {
        assertThatThrownBy(() -> new LlmRequest("  ", "提示词正文", "{}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("模板号");
        assertThat(LlmRequest.of("T-01@v1", "提示词正文", "{}").templateId()).isEqualTo("T-01@v1");
    }

    @Test
    @DisplayName("提示词正文不能为 null：没有正文传空串，表示「未接入」而不是「随便发」")
    void requestRejectsNullPrompt() {
        assertThatThrownBy(() -> new LlmRequest("T-06@v1", null, "{}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("提示词正文");
    }
}
