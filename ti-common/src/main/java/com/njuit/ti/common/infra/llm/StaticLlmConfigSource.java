package com.njuit.ti.common.infra.llm;

import java.util.Objects;

/**
 * 静态配置源（tasks 5.5.8）：直接返回注入的 {@link LlmProperties}，不做任何合并与缓存。
 *
 * <p><b>这是「其余五个服务行为不变」的保证。</b>它们没有配置页、不需要热加载，
 * 用这个实现就等于回到 v3.0 之前的语义——配置只在启动时读一次。
 *
 * <p><b>返回的是同一个对象，不是副本。</b>刻意如此：{@code LlmProperties} 由 Spring 绑定后
 * 就没人再改它，复制一份只会多一次无意义的分配。若将来有人在此加缓存或合并逻辑，
 * 那个逻辑应当写在自己的实现里，而不是把这里改成「有时是副本、有时是原件」。
 */
public final class StaticLlmConfigSource implements LlmConfigSource {

    private final LlmProperties properties;

    public StaticLlmConfigSource(LlmProperties properties) {
        this.properties = Objects.requireNonNull(properties, "配置不能为空");
    }

    @Override
    public LlmProperties current() {
        return properties;
    }
}
