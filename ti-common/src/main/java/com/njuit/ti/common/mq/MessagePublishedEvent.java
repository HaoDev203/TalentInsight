package com.njuit.ti.common.mq;

/** 进程内消息事件：监听器与 MQ 消费侧拿到同一个 Message 值对象。 */
public record MessagePublishedEvent(MessagePublisher.Message message) {
}
