package com.njuit.ti.common.infra.llm;

/**
 * 离线固定结果客户端（tasks 5.5.3；plan 9.1）。
 *
 * <p>只在 {@code --spring.profiles.active=fake-llm} 时由 {@code LlmAutoConfiguration}
 * 装配，<b>不打进生产 profile</b>：生产默认走 {@link HttpLlmClient}（未配地址则显式降级），
 * 不会悄悄返回一个编造的固定结果。
 *
 * <p>类本身不带 {@code @Profile}：它在 ti-common，业务服务的组件扫描扫不到，
 * profile 判定集中在自动配置一处，避免「注解写了但没被扫描」这种静默失效。
 */
public final class FakeLlmClient implements LlmClient {

    private final String fixedResponse;

    public FakeLlmClient(String fixedResponse) {
        this.fixedResponse = fixedResponse == null ? "{\"items\":[]}" : fixedResponse;
    }

    @Override
    public ExtractResult call(LlmRequest request) {
        return ExtractResult.ok(fixedResponse);
    }
}
