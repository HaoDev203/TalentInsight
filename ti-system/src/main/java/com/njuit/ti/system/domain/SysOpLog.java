package com.njuit.ti.system.domain;

import com.njuit.ti.common.enums.LogEventType;
import com.njuit.ti.common.enums.LogResult;

import java.time.LocalDateTime;

/**
 * 操作与登录日志（`db-design` §6.2.7 {@code sys_op_log}；REQ-36、NFR-10、plan 7.4）。
 *
 * <p><b>只增不改不删</b>：全部字段 final，无 setter、无 delete/remove——库里也不给
 * UPDATE/DELETE 权限（V2 只授 INSERT/SELECT）。日志一旦可改，审计就只剩「系统说它没错」。
 *
 * <p><b>五要素</b>（缺一不可）：操作人（{@code userId}/{@code username}）、业务对象
 * （{@code bizType}/{@code bizId}）、动作（{@code action}）、时刻（{@code occurredAt}）、
 * 结果（{@code result}）。登录/登出事件没有业务对象，{@code userId} 与 {@code bizType} 都允许为空
 * （登录失败时还没认出是谁）——但反过来，业务操作行缺任何一个都会被拒：
 * 「谁在什么时候对什么做了什么、成没成」少一格，这条日志就回答不了审计的问题。
 *
 * <p><b>{@code traceId} 由构造入参注入</b>，不在类内取 MDC：取 MDC 就要起 ThreadLocal，
 * 单测必须先摆好上下文，异步线程还会丢失——把 traceId 当普通字段传，回放一段日志时最省事。
 *
 * <p>对应 tasks 2.3.16。
 */
public final class SysOpLog {

    private final Long id;
    private final LogEventType eventType;
    private final Long userId;
    private final String username;
    private final String action;
    private final String module;
    private final String bizType;
    private final String bizId;
    private final String detailJson;
    private final String ip;
    private final String userAgent;
    private final String traceId;
    private final LogResult result;
    private final LocalDateTime occurredAt;

    public SysOpLog(Long id, LogEventType eventType, Long userId, String username, String action,
                    String module, String bizType, String bizId, String detailJson,
                    String ip, String userAgent, String traceId,
                    LogResult result, LocalDateTime occurredAt) {
        this.id = id;
        this.eventType = requireArg(eventType, "事件类型不能为空（CK-81）");
        this.action = requireText(action, "动作不能为空");
        this.result = requireArg(result, "操作结果不能为空（成功/失败）");
        this.occurredAt = requireArg(occurredAt, "发生时刻不能为空");
        this.username = trimToNull(username);
        this.module = trimToNull(module);
        this.bizId = trimToNull(bizId);
        this.detailJson = trimToNull(detailJson);
        this.ip = trimToNull(ip);
        this.userAgent = trimToNull(userAgent);
        this.traceId = trimToNull(traceId);

        if (eventType.isAuthenticationEvent()) {
            if (trimToNull(bizType) != null) {
                throw new IllegalArgumentException(
                        "登录/登出事件不得携带业务对象类型（biz_type）：" + bizType);
            }
            this.userId = userId;
            this.bizType = null;
        } else {
            this.userId = requireArg(userId, "业务操作必须记录操作人（user_id）");
            this.bizType = requireText(bizType, "业务操作必须记录业务对象类型（biz_type）");
        }
    }

    public Long id() {
        return id;
    }

    public LogEventType eventType() {
        return eventType;
    }

    public Long userId() {
        return userId;
    }

    public String username() {
        return username;
    }

    public String action() {
        return action;
    }

    public String module() {
        return module;
    }

    public String bizType() {
        return bizType;
    }

    public String bizId() {
        return bizId;
    }

    public String detailJson() {
        return detailJson;
    }

    public String ip() {
        return ip;
    }

    public String userAgent() {
        return userAgent;
    }

    public String traceId() {
        return traceId;
    }

    public LogResult result() {
        return result;
    }

    public LocalDateTime occurredAt() {
        return occurredAt;
    }

    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    private static String requireText(String value, String message) {
        String text = trimToNull(value);
        if (text == null) {
            throw new IllegalArgumentException(message);
        }
        return text;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
