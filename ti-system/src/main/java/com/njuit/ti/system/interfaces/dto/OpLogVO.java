package com.njuit.ti.system.interfaces.dto;

import java.time.LocalDateTime;

/**
 * 审计日志视图（`GET /op-logs`；plan 6.2；tasks 3.10.6）。
 *
 * <p>只读（审计员无改删路径）；traceId 是独立字段，便于按链路串起跨服务日志（1.4.4 实测）。
 */
public record OpLogVO(
        Long id,
        String eventType,
        Long userId,
        String username,
        String action,
        String module,
        String bizType,
        String bizId,
        LocalDateTime occurredAt,
        String result,
        String traceId) {
}
