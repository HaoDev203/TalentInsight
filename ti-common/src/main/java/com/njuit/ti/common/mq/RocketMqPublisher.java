package com.njuit.ti.common.mq;

import java.util.Objects;

/**
 * RocketMQ 发布实现（tasks 5.6.7；profile=mq）。
 *
 * <p>发送失败按固定次数重试，耗尽后抛 {@link MessagePublishException}；不静默丢弃。
 * 退避间隔可配置，测试传 0，不 sleep。
 */
public final class RocketMqPublisher implements MessagePublisher {

    private final RocketMqSender sender;
    private final int maxAttempts;
    private final long backoffMs;

    public RocketMqPublisher(RocketMqSender sender) {
        this(sender, 3, 100L);
    }

    public RocketMqPublisher(RocketMqSender sender, int maxAttempts, long backoffMs) {
        this.sender = Objects.requireNonNull(sender, "RocketMQ 发送器不能为空");
        if (maxAttempts < 1 || backoffMs < 0) {
            throw new IllegalArgumentException("重试次数必须为正、退避不能为负");
        }
        this.maxAttempts = maxAttempts;
        this.backoffMs = backoffMs;
    }

    @Override
    public void publish(Message message) {
        Objects.requireNonNull(message, "消息不能为空");
        Exception last = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                sender.send(message);
                return;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new MessagePublishException("消息发送被中断：" + message.topic(), e);
            } catch (Exception e) {
                last = e;
                if (attempt < maxAttempts && backoffMs > 0) {
                    try {
                        Thread.sleep(backoffMs);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new MessagePublishException("消息重试被中断：" + message.topic(), interrupted);
                    }
                }
            }
        }
        throw new MessagePublishException("消息发送重试耗尽（" + maxAttempts + " 次）："
                + message.topic() + "/" + message.key(), last);
    }
}
