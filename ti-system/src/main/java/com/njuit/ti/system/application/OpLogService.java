package com.njuit.ti.system.application;

import com.njuit.ti.common.enums.LogEventType;
import com.njuit.ti.common.enums.LogResult;
import com.njuit.ti.system.domain.SysOpLog;
import com.njuit.ti.system.domain.repository.SysOpLogRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * 操作日志服务（tasks 3.9.8；SCN-09、REQ-36、AC-43、NFR-10、plan 7.4）。
 *
 * <p><b>只增不改不删</b>：本类只有 logXxx 追加与 findRecent 只读查询，没有任何修改/删除入口——
 * 日志一旦可改，审计结论就只剩「系统说它没错」。数据库账号对该表也只有 INSERT/SELECT 权限。
 *
 * <p><b>失败也记</b>（NFR-10）：登录成功与失败各写一条，否则「连续登录失败」这种最需要告警的
 * 信号会被滤掉。五要素由 {@link SysOpLog} 构造期校验，本类不绕过、不重复判断。
 *
 * <p>{@code @AuditLog} 切面的异步写与失败不吞（不阻塞主流程）属 Phase 5 的 infra 件
 * （同 P-49 的边界），本阶段只做可脱网验证的核心追加与查询。
 */
@Service
public final class OpLogService {

    private final SysOpLogRepository repository;

    public OpLogService(SysOpLogRepository repository) {
        this.repository = Objects.requireNonNull(repository, "操作日志仓储不能为空");
    }

    /** 登录/登出留痕（认证事件无业务对象，聚合自动置 bizType 为空）。 */
    public void logLogin(String username, LogResult result, String ip, String traceId) {
        repository.append(new SysOpLog(null, LogEventType.LOGIN, null, username,
                "登录", "system", null, null, null, ip, null, traceId, result, LocalDateTime.now()));
    }

    /** 业务操作留痕（五要素齐备，缺操作人/业务对象由聚合拒绝）。 */
    public void logOperation(Long userId, String username, String bizType, String bizId,
                             String action, String traceId, LogResult result) {
        logOperation(userId, username, bizType, bizId, action, null, traceId, result);
    }

    /**
     * 带变更前后的业务操作留痕（tasks 4.4.18：`detail_json` 存前后值）。
     *
     * <p><b>为什么需要这一版。</b>参数变更的审计只有「谁改了哪个键」回答不了「改成了什么」——
     * 事后追查一次错误配置时，没有 before/after 就只能靠猜。而密钥类字段的 before/after
     * 必须由调用方**先掩码**再传进来：本方法不认得哪个字段敏感，也不该认得。
     *
     * @param detailJson 变更明细（JSON 字符串）；null 表示无明细
     */
    public void logOperation(Long userId, String username, String bizType, String bizId,
                             String action, String detailJson, String traceId, LogResult result) {
        repository.append(new SysOpLog(null, LogEventType.BIZ_OPERATION, userId, username,
                action, null, bizType, bizId, detailJson, null, null, traceId, result,
                LocalDateTime.now()));
    }

    /** 审计员只读查询：最近 N 条，按发生时间倒序（仓储保证）。 */
    public List<SysOpLog> findRecent(int limit) {
        return repository.findRecent(limit);
    }
}
