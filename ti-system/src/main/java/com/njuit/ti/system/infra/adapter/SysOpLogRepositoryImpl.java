package com.njuit.ti.system.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.enums.LogEventType;
import com.njuit.ti.common.enums.LogResult;
import com.njuit.ti.system.domain.SysOpLog;
import com.njuit.ti.system.domain.repository.SysOpLogRepository;
import com.njuit.ti.system.infra.mapper.SysOpLogMapper;
import com.njuit.ti.system.infra.po.SysOpLogPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import org.springframework.context.annotation.Profile;

/**
 * {@link SysOpLogRepository} 的 MySQL 实现（tasks 5.1.6）。
 *
 * <p><b>只增不改不删</b>（{@code sys_op_log} 无 {@code updated_at} / {@code is_deleted}，
 * 数据库账号也只有 INSERT/SELECT）：审计日志的价值在于不可回溯地修改，
 * 本实现因此刻意不提供 update/delete。
 *
 * <p>写入不做去重或合并：同一秒的两次操作用 {@code trace_id} 区分，而不是靠时间戳。
 */
@Profile("!test")
@Repository
public class SysOpLogRepositoryImpl implements SysOpLogRepository {

    private final SysOpLogMapper logs;

    public SysOpLogRepositoryImpl(SysOpLogMapper logs) {
        this.logs = logs;
    }

    @Override
    public void append(SysOpLog log) {
        SysOpLogPO po = new SysOpLogPO();
        po.id = null;
        po.eventType = log.eventType().code();
        po.userId = log.userId();
        po.username = log.username();
        po.action = log.action();
        po.module = log.module();
        po.bizType = log.bizType();
        po.bizId = log.bizId();
        po.detailJson = log.detailJson();
        po.ip = log.ip();
        po.userAgent = log.userAgent();
        po.traceId = log.traceId();
        po.result = log.result().code();
        po.occurredAt = log.occurredAt();
        logs.insert(po);
    }

    @Override
    public List<SysOpLog> findRecent(int limit) {
        return logs.selectList(Wrappers.<SysOpLogPO>query()
                        .orderByDesc("occurred_at").orderByDesc("id")
                        .last("LIMIT " + Math.max(1, limit)))
                .stream().map(SysOpLogRepositoryImpl::toDomain).toList();
    }

    private static SysOpLog toDomain(SysOpLogPO po) {
        LogEventType eventType = LogEventType.of(po.eventType)
                .orElseThrow(() -> new IllegalStateException("sys_op_log.event_type 非法：" + po.eventType));
        LogResult result = LogResult.of(po.result)
                .orElseThrow(() -> new IllegalStateException("sys_op_log.result 非法：" + po.result));
        return new SysOpLog(po.id, eventType, po.userId, po.username, po.action, po.module,
                po.bizType, po.bizId, po.detailJson, po.ip, po.userAgent, po.traceId,
                result, po.occurredAt);
    }
}
