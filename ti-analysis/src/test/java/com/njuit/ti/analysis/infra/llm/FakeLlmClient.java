package com.njuit.ti.analysis.infra.llm;

import com.njuit.ti.common.infra.llm.ExtractResult;
import com.njuit.ti.common.infra.llm.LlmClient;
import com.njuit.ti.common.infra.llm.LlmRequest;

import java.util.ArrayList;
import java.util.List;

/**
 * 共享 {@link LlmClient} 的测试替身（Phase 3 期间放在测试源集，5.5.3 的生产 Fake 在 ti-common）。
 * 记录每次调用的模板号，便于断言「抽取走 T-01 模板」。
 */
public final class FakeLlmClient implements LlmClient {

    private final List<String> templateIds = new ArrayList<>();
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
        return next;
    }

    public List<String> templateIds() {
        return List.copyOf(templateIds);
    }

    public int callCount() {
        return templateIds.size();
    }
}
