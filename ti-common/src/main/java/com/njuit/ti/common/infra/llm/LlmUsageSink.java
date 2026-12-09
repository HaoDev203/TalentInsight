package com.njuit.ti.common.infra.llm;

/**
 * 模型调用用量上报端口（tasks 5.5.8；spec REQ-48、D-43）。
 *
 * <p><b>埋点在客户端，不在业务服务。</b>{@link HttpLlmClient} 是所有调用的唯一出口，
 * 在这里上报能保证「一次调用恰好一行」；如果每个业务服务各写一份，迟早会出现
 * 「T-06 有记录、T-01 漏了」这种只在复盘时才发现的不一致。
 *
 * <p><b>失败隔离是硬要求。</b>实现抛出的任何异常都必须被调用方吞掉并记日志——
 * 计量是旁路，不能因为它写不进去，就让一次本来成功的分析变成失败。
 *
 * <p><b>默认实现是空操作</b>（{@link LlmAutoConfiguration} 提供），因此其余五个服务
 * 引入这个端口后行为不变、也没有多一次数据库写入。
 */
@FunctionalInterface
public interface LlmUsageSink {

    /**
     * 上报一次调用结果。**不得抛出异常**——实现方应在内部消化所有故障。
     *
     * @param record 用量记录，非空
     */
    void record(LlmUsageRecord record);

    /** 空实现：不落库、不记日志。 */
    LlmUsageSink NOOP = record -> {
        // 刻意留空：默认部署没有调用记录表（其余五个服务的常态）
    };
}
