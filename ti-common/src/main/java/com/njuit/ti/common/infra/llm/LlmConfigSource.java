package com.njuit.ti.common.infra.llm;

/**
 * 模型配置来源端口（tasks 5.5.8；spec D-39 v3.0、D-42）。
 *
 * <p><b>为什么需要这个端口。</b>`ti.llm.*` 原先是启动期绑定的 {@code @ConfigurationProperties}：
 * 进程起来之后改库不改内存。要让「页面上改完配置能生效」成立，就必须把「取配置」从
 * 「构造时读一次字段」变成「每次调用时问一句」。
 *
 * <p><b>默认实现行为完全不变。</b>{@link StaticLlmConfigSource} 原样返回注入的那份
 * {@code LlmProperties}，所以另外五个服务（collection / governance / resource / system /
 * gateway）在这个端口引入后**一行都不用改**。只有真正需要热加载的 `ti-analysis`
 * 提供自己的实现（读库 + 回落环境变量 + TTL 缓存）。
 *
 * <p><b>实现必须线程安全。</b>模型调用在 {@code AiTaskRegistry} 的线程池里执行，多线程会同时
 * 调 {@link #current()}；缓存实现要么不可变、要么自己加够同步。
 */
public interface LlmConfigSource {

    /**
     * 取「此刻应当使用」的配置。
     *
     * @return 非空配置快照；实现可以每次返回新实例，也可以返回同一份不可变实例。
     *         调用方**不得**修改返回对象的字段——它是共享的
     */
    LlmProperties current();
}
