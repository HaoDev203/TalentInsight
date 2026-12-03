package com.njuit.ti.common.config;

import com.njuit.ti.common.mq.MessagePublisher;
import com.njuit.ti.common.mq.SpringEventPublisher;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;

/** 消息开发默认：进程内 Spring 事件（tasks 5.6.6）。profile=mq 的实现由业务域装配。 */
@AutoConfiguration
public class MqAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(MessagePublisher.class)
    public MessagePublisher springEventPublisher(ApplicationEventPublisher events) {
        return new SpringEventPublisher(events);
    }
}
