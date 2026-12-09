package com.njuit.ti.collection.domain.repository;

import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.common.enums.ImportTaskState;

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
 *   <li>**{@code saveIfState} 不是「改状态」**：它收的是已经推进好的聚合，只多加一个
 *       「当前状态必须仍是 X」的前置条件，故不破坏上面两条——状态怎么变仍由聚合决定。</li>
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

    /**
     * 条件回写（乐观并发控制）：**只有库里的状态仍等于 {@code expected} 时才写回整个聚合**。
     *
     * <p><b>为什么必须有这个方法（tasks 3.1.15，缺口 P-93）。</b>「读聚合 → 在内存判转移 →
     * 整行 {@code save}」在并发下不是原子的：两个 `/field-map` 请求（前端重复点击、网关重试）
     * 各自读到「待校验」，各自的内存判定都合法，于是**同一条管道被启动两次**。后果不是
     * 简单的重复劳动——两个后台线程会各自写同一批 `imp_row_result`，后者撞唯一键
     * `uk_row` 失败后走 {@code markFailed}，把**已经正常入库的任务**打成「失败」，
     * 界面上表现为「任务失败、但逐行结果里有几行是成功的」（2026-12-06 真机复现）。
     *
     * <p>守卫放在「启动闸门」这一处即可：一旦只有一个执行者拿到推进权，后面的六步
     * 都在同一线程内顺序执行，不存在别的并发写者。
     *
     * @param expected 期望的**当前**状态（调用方刚从库里读到的那个）
     * @return {@code true} 表示本次写成功、调用方独占后续流程；{@code false} 表示状态已被别人改过
     */
    boolean saveIfState(ImportTask task, ImportTaskState expected);
}
