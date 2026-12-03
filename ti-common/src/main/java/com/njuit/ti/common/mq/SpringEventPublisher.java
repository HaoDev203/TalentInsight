package com.njuit.ti.common.mq;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ApplicationEvent;

import java.util.Objects;

/** 开发默认：同步发布 Spring 事件（tasks 5.6.6）。监听器异常由 Spring 原样传播。 */
public final class SpringEventPublisher implements MessagePublisher {

    private final ApplicationEventPublisher events;

    public SpringEventPublisher(ApplicationEventPublisher events) {
        this.events = Objects.requireNonNull(events, "Spring 事件发布器不能为空");
    }

    @Override
    public void publish(Message message) {
        events.publishEvent(new MessagePublishedEvent(message));
    }
}
