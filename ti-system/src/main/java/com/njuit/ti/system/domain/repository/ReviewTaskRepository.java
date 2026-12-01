package com.njuit.ti.system.domain.repository;

import com.njuit.ti.system.domain.ReviewTask;

import java.util.Optional;

/**
 * 复核任务仓储端口（`sys_approval`；REQ-35、AC-42、BI-07）。
 *
 * <p>调用点：3.9.6 `ReviewService`（申请 / 复核 / 过期）。两个方法：按 id 取、整体回写。
 *
 * <p>**没有 `findPending`**：待复核列表属于界面查询，其筛选条件（业务类型、提交人、
 * 时间窗）尚未在 tasks 里定；在此刻加一个「取全部待复核」的方法，等于让 3.9.6
 * 顺手拿它当列表接口，而 N 条全量加载在大表上会直接拖垮页面。
 *
 * <p>**自审拦截不在本端口**：`ReviewTask.approve` 已按 `CK-76` 抛 40301（2.3.17 落地），
 * 端口再判一次就是两处口径，且容易给出不同错误码。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface ReviewTaskRepository {

    /** 调用方：tasks 3.9.6（复核前读取，含状态与提交人校验）。 */
    Optional<ReviewTask> findById(long reviewTaskId);

    /**
     * 新建或整体回写（主键为空即新建，实现侧回填 id）。
     *
     * <p>调用方：tasks 3.9.6（提交复核 / 通过 / 驳回 / 过期）。
     */
    ReviewTask save(ReviewTask reviewTask);
}
