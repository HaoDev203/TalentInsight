package com.njuit.ti.collection.domain.repository;

import com.njuit.ti.collection.domain.ImportRowResult;

import java.util.List;

/**
 * 逐行结果仓储端口（`imp_row_result`）。
 *
 * <p>调用点只有 tasks 3.1.8 的一处：每批次把该批逐行结果整批落库，并支持按任务取回
 * 失败清单供导出。**没有单条 `save`**——逐行结果是「一批的结论」，单条写入会让
 * 「行数 = 导入行数」这条判据（含被拒行）失去原子性依据。
 *
 * <p>唯一键 `uk_row (task_id, row_no)`：同一任务同一行号只允许一条，
 * 冲突说明调用方把同一行重复落了两次，替身与集成测试都按 40901 报（tasks 2.5.2）。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface ImportRowResultRepository {

    /**
     * 整批落库（同一批次一个事务边界，由 application 层划分）。
     *
     * <p>调用方：tasks 3.1.8 `PostPersistService`。
     */
    void saveAll(List<ImportRowResult> rows);

    /**
     * 按任务取全部逐行结果（含成功与失败行），用于失败清单导出。
     *
     * <p>调用方：tasks 3.1.8（导出失败清单）、3.1.1（断言失败任务可定位到行号）。
     */
    List<ImportRowResult> findByTask(long taskId);
}
