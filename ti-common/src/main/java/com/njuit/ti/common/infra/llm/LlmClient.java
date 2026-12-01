package com.njuit.ti.common.infra.llm;

/**
 * 共享模型客户端端口（tasks 5.5.1 / 5.5.2；plan 5.3、3.6）。
 *
 * <p><b>所有故障都在实现内降级为 {@link ExtractResult#unavailable(String)}，不向业务层抛异常</b>
 * （超时 / 429 / 5xx / 非法 JSON 走同一出口，靠 traceId 区分，见 plan 变更记录 v0.2 的 AI 裁决）。
 * 业务层只需判一次 {@code unavailable}，不必在每处重复 catch——忘了 catch 的后果是整批帖入库失败，
 * 与 BI-09「先入库、后补抽」直接冲突。
 *
 * <p>本接口在 Phase 3 由人类裁决提前落地（只落契约与三态结果，不落 HTTP 客户端），
 * 使 3.4 的抽取/判定服务可以用同一个 Fake。超时、重试、熔断的实现仍归 5.5.1~5.5.3。
 */
public interface LlmClient {

    /** 发起一次模型调用；任何故障都返回 unavailable 结果而不是抛出。 */
    ExtractResult call(LlmRequest request);
}
