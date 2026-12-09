package com.njuit.ti.common.infra.llm;

import java.util.Objects;

/**
 * 模型调用请求（tasks 5.5.2 / 5.5.6；plan 5.3.1）。
 *
 * <p><b>为什么必须带正文。</b>v0.15 之前这里只有 {@code templateId} 与 {@code inputJson}，
 * 而客户端把报文拼成 {@code {"templateId":"T-06@v1","input":{...}}} 发给模型。模型收到的
 * 是一个它无法理解的编号——它没有这份模板文档。结果是「配了地址也只会乱答」，
 * 而且看起来像「模型不行」，不像「我们发错了」。
 *
 * <p>现在的报文是 OpenAI 兼容的 {@code messages}：{@code system} 放本模板正文，
 * {@code user} 放输入 JSON。正文来自 {@code prompts/T-0x.md}（ai-prompts §0.5：
 * 模板正文以文档为准，代码里不得内联）。
 *
 * <p><b>允许正文为空串，但这个值是「没有正文」的显式表达</b>：客户端见到空正文会直接
 * 降级为 {@code unavailable}，不会把编号当提示词发出去。v0.50 起 T-02 / T-05 已接入
 * {@code prompts/T-0x.md} 正文；其余模板若仍未接入，仍按「显式不可用」处理，
 * 不得伪造正文（见 plan 5.3.1 的偏差登记）。
 */
public record LlmRequest(String templateId, String promptText, String inputJson) {

    public LlmRequest {
        if (templateId == null || templateId.isBlank()) {
            throw new IllegalArgumentException("模板号不能为空（须形如 T-01@v1）");
        }
        if (promptText == null) {
            throw new IllegalArgumentException("提示词正文不能为 null；没有正文请传空串（表示未接入）");
        }
        Objects.requireNonNull(inputJson, "输入 JSON 不能为空（无输入时传空对象，不传 null）");
    }

    /** 离线开发与测试用的便捷构造。 */
    public static LlmRequest of(String templateId, String promptText, String inputJson) {
        return new LlmRequest(templateId, promptText, inputJson);
    }
}
