package com.njuit.ti.analysis.infra.mq;

import com.njuit.ti.common.mq.RocketMqSender;
import jakarta.annotation.PreDestroy;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

/** RocketMQ 客户端适配（5.6.7，profile=mq）；依赖只在本类出现。 */
@Profile("mq")
@Repository
public class RocketMqClientSender implements RocketMqSender {

    private final DefaultMQProducer producer;

    public RocketMqClientSender(@Value("${ti.mq.name-server:}") String nameServer) {
        if (nameServer == null || nameServer.isBlank()) {
            throw new IllegalArgumentException("启用 profile=mq 时必须配置 ti.mq.name-server");
        }
        producer = new DefaultMQProducer("talentinsight-producer");
        producer.setNamesrvAddr(nameServer);
        try {
            producer.start();
        } catch (org.apache.rocketmq.client.exception.MQClientException e) {
            throw new IllegalStateException("RocketMQ producer 启动失败：" + nameServer, e);
        }
    }

    @Override
    public void send(com.njuit.ti.common.mq.MessagePublisher.Message message) throws Exception {
        org.apache.rocketmq.common.message.Message rm = new org.apache.rocketmq.common.message.Message(
                message.topic(), message.payload().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        rm.setKeys(message.key());
        producer.send(rm);
    }

    @PreDestroy
    public void shutdown() {
        producer.shutdown();
    }
}
