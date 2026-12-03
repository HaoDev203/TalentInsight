package com.njuit.ti.common.mq;

/** 消息重试耗尽后的显式失败；调用方必须感知，不得静默丢弃。 */
public class MessagePublishException extends RuntimeException {

    public MessagePublishException(String message, Throwable cause) {
        super(message, cause);
    }
}
