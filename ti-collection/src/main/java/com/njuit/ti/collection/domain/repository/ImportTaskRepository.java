package com.njuit.ti.collection.domain.repository;

import com.njuit.ti.collection.domain.ImportTask;

import java.util.Optional;

/**
 * 导入任务仓储端口（`imp_task` 聚合根）。
 *
 * <p>方法集不是 CRUD 全集，而是**逐个调用点反推**出来的——两个方法分别对应
 * tasks 3.1.2（`ImportTaskService` 创建 / 查询进度 / 取消）与 3.1.8
 * （`PostPersistService` 落行结果前取任务归属）。没有调用方的方法一律不加：
 * 端口多一个方法，Phase 5 就多一段无消费者的持久化实现。
 *
 * <p>两点刻意约定：
 * <ol>
 *   <li>**没有 `updateProgress`**：进度与状态都是聚合内部演进的，调用方只能拿到聚合、
 *       调 {@code recordRows()} / {@code transitTo()}，再整体 {@code save}。
 *       若这里开一个「直接改进度数字」的方法，状态机与进度的一致性就没人守了
 *       （{@code progressPercent()} 依赖两者同时成立）；</li>
 *   <li>**取消不用单独方法**：取消是状态机的一条边（`CANCELED`），走 {@code save}
 *       回写，端口层不该知道「取消」这个业务词。</li>
 * </ol>
 *
 * <p>对应 tasks 2.5.1。
 */
public interface ImportTaskRepository {

    /**
     * 新建或整体回写（主键为空即新建，实现侧负责回填 id）。
     *
     * <p>调用方：tasks 3.1.2 `ImportTaskService`。
     */
    ImportTask save(ImportTask task);

    /**
     * 按任务 id 取聚合；不存在返回空，由调用方决定报 40401 还是当参数错处理。
     *
     * <p>调用方：tasks 3.1.2（查询进度 / 取消）、3.1.8（落 `imp_row_result` 前取任务归属）。
     */
    Optional<ImportTask> findById(long taskId);
}
