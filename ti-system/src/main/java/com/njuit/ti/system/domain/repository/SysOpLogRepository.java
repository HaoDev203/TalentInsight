package com.njuit.ti.system.domain.repository;

import com.njuit.ti.system.domain.SysOpLog;

import java.util.List;

/**
 * 操作日志仓储端口（`sys_op_log`；REQ-36、AC-43、NFR-10）。
 *
 * <p>调用点：3.9.8 `OpLogService`（登录 / 操作留痕）、3.9.7 的审计查询。
 *
 * <p>**只有 `append` 与只读查询，没有 update / delete**：plan 7.4 要求「只增不改不删」，
 * 且数据库账号对该表只有 INSERT 与 SELECT 权限（V2 授权）。端口若提供删除，
 * 等于在类型上允许做一件数据库会拒绝的事——那种「写得出、跑不通」的方法最容易被
 * 误用到生产才发现。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface SysOpLogRepository {

    /**
     * 追加一条日志（实现侧回填 id 与入库时间）。
     *
     * <p>调用方：tasks 3.9.8 `OpLogService`（含 `@AuditLog` 切面）。
     */
    void append(SysOpLog log);

    /**
     * 最近的 N 条（按发生时间倒序），用于审计员查看。
     *
     * <p>调用方：tasks 3.9.7 / 3.9.8。
     *
     * @param limit 取数条数，必须为正
     */
    List<SysOpLog> findRecent(int limit);
}
