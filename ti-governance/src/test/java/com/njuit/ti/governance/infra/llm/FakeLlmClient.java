package com.njuit.ti.governance.infra.llm;

import com.njuit.ti.common.infra.llm.ExtractResult;
import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmRequest;

import java.util.ArrayList;
import java.util.List;

/** 治理侧测试用的共享 LLM 替身（5.5.3 的生产 Fake 落地后可直接替换）。 */
public final class FakeLlmClient implements LlmClient {

    private final List<String> templateIds = new ArrayList<>();
    private final List<String> promptTexts = new ArrayList<>();
    private ExtractResult next = ExtractResult.unavailable("未配置 Fake 返回值");

    public FakeLlmClient returning(String json) {
        next = ExtractResult.ok(json);
        return this;
    }

    public FakeLlmClient failing(String reason) {
        next = ExtractResult.unavailable(reason);
        return this;
    }

    @Override
    public ExtractResult call(LlmRequest request) {
        templateIds.add(request.templateId());
        promptTexts.add(request.promptText());
        return next;
    }

    public List<String> templateIds() {
        return List.copyOf(templateIds);
    }

    /** 每次请求的 system 正文；空串即「模板没接进去」，生产客户端会据此降级 unavailable。 */
    public List<String> promptTexts() {
        return List.copyOf(promptTexts);
    }

    public int callCount() {
        return templateIds.size();
    }
}
