package com.njuit.ti.common.infra.llm;

import java.util.Objects;

/**
 * 模型调用请求（tasks 5.5.2 的共享契约；Phase 3 为 3.4 抽取/判定提前落接口）。
 *
 * <p>只带模板号与输入 JSON：Prompt 全文在 `ai-prompts.md`，由调用方选用并填入
 * {@code templateId}（形如 {@code T-01@v1}）；客户端不认识业务实体，也不解析业务字段。
 * 这样 analysis 的标签抽取、governance 的岗位判定/赛道判定共用一条出站通道。
 */
public record LlmRequest(String templateId, String inputJson) {

    public LlmRequest {
        if (templateId == null || templateId.isBlank()) {
            throw new IllegalArgumentException("模板号不能为空（须形如 T-01@v1）");
        }
        Objects.requireNonNull(inputJson, "输入 JSON 不能为空（无输入时传空对象，不传 null）");
    }

    /** 离线开发与测试用的便捷构造。 */
    public static LlmRequest of(String templateId, String inputJson) {
        return new LlmRequest(templateId, inputJson);
    }
}
