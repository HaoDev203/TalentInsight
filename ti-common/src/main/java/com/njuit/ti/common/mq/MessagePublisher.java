package com.njuit.ti.common.mq;

import java.util.Objects;

/**
 * 消息发布端口（tasks 5.6.6；ARCH-AD-02、plan 5.5）。
 *
 * <p>RocketMQ 不常驻（DV-07），开发默认用进程内 Spring 事件；两者实现同一契约，
 * 业务调用点不感知中间件是否启用。发布失败必须显式抛出，不能吞异常假装成功。
 */
public interface MessagePublisher {

    void publish(Message message);

    record Message(String topic, String key, String payload) {
        public Message {
            Objects.requireNonNull(topic, "消息 topic 不能为空");
            Objects.requireNonNull(key, "消息 key 不能为空");
            Objects.requireNonNull(payload, "消息 payload 不能为空");
            if (topic.isBlank() || key.isBlank()) {
                throw new IllegalArgumentException("消息 topic/key 不能为空白");
            }
        }
    }
}
