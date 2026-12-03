package com.njuit.ti.common.mq;

/**
 * RocketMQ 发送端口（tasks 5.6.7）。
 *
 * <p>客户端依赖隔离在 ti-analysis；ti-common 只保留重试策略与端口，避免网关等
 * 所有服务被拖进 RocketMQ 的 Netty 依赖树。
 */
public interface RocketMqSender {

    void send(MessagePublisher.Message message) throws Exception;
}
