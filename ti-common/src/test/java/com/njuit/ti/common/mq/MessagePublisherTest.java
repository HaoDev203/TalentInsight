package com.njuit.ti.common.mq;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** tasks 5.6.5：两种实现消费结果一致；MQ 失败重试且不静默丢弃。 */
class MessagePublisherTest {

    @Test
    void springAndMqDeliverSameMessage() {
        List<MessagePublishedEvent> events = new ArrayList<>();
        MessagePublisher spring = new SpringEventPublisher(new org.springframework.context.ApplicationEventPublisher() {
            @Override
            public void publishEvent(ApplicationEvent event) {
                // 本实现发布的是普通 record 事件，不走这个重载
            }

            @Override
            public void publishEvent(Object event) {
                if (event instanceof MessagePublishedEvent published) {
                    events.add(published);
                }
            }
        });
        List<MessagePublisher.Message> mqMessages = new ArrayList<>();
        MessagePublisher mq = new RocketMqPublisher(mqMessages::add, 1, 0);
        MessagePublisher.Message message = new MessagePublisher.Message("report", "2026", "{\"year\":2026}");

        spring.publish(message);
        mq.publish(message);

        assertThat(events).singleElement().satisfies(e -> {
            assertThat(e.message().topic()).isEqualTo(message.topic());
            assertThat(e.message().key()).isEqualTo(message.key());
            assertThat(e.message().payload()).isEqualTo(message.payload());
        });
        assertThat(mqMessages).containsExactly(message);
    }

    @Test
    void mqRetriesUntilSuccess() {
        AtomicInteger attempts = new AtomicInteger();
        MessagePublisher mq = new RocketMqPublisher(message -> {
            if (attempts.incrementAndGet() < 3) {
                throw new IllegalStateException("temporary");
            }
        }, 3, 0);

        mq.publish(new MessagePublisher.Message("topic", "key", "payload"));
        assertThat(attempts).hasValue(3);
    }

    @Test
    void mqFailureIsExplicitAfterRetries() {
        AtomicInteger attempts = new AtomicInteger();
        MessagePublisher mq = new RocketMqPublisher(message -> {
            attempts.incrementAndGet();
            throw new IllegalStateException("broker down");
        }, 2, 0);

        assertThatThrownBy(() -> mq.publish(new MessagePublisher.Message("topic", "key", "payload")))
                .isInstanceOf(MessagePublishException.class)
                .hasMessageContaining("重试耗尽");
        assertThat(attempts).hasValue(2);
    }

    @Disabled("虚机未部署 RocketMQ；启用 profile=mq 并启动 name server + broker 后移除本注解")
    @Test
    void realRocketMqContract() {
        MessagePublisher mq = new RocketMqPublisher(message -> { }, 1, 0);
        mq.publish(new MessagePublisher.Message("topic", "key", "payload"));
    }
}
