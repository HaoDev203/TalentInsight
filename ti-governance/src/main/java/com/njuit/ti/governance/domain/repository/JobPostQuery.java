package com.njuit.ti.governance.domain.repository;

import com.njuit.ti.governance.domain.PostRecord;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 发布帖只读查询端口（`job_post`，治理侧只有 SELECT；REQ-06/09、AC-07/08/12）。
 *
 * <p><b>为什么按 id 查，而不是按导入任务查。</b>`job_post` 没有 `task_id` 列——批次归属在
 * `imp_row_result(task_id, post_id)` 上，而那张表只授给 `ti_collection`（`V2` B-1 段）。
 * 治理侧若按任务号直连，就必须再要一张表的读权限，或者跨服务调用，两种都不该为「顺手」而做。
 * 故批次成员由调用方给出（Phase 4 由接口层从导入结果取），本端口只按 id 取帖子。
 *
 * <p><b>只有两个方法，没有写入。</b>治理侧对 `job_post` 的写权限为零（plan 4.1 R1）：
 * 归一写的是 `job_title.std_position_id`，清洗写的是规则目标字段，都不是这张表的归属。
 * 端口不提供 `save`，是为了让「治理服务能改发布帖」这件事在编译期就不成立。
 *
 * <p>对应 tasks 2.5.1（端口登记）、3.2.3 / 3.2.4 / 3.2.9。
 */
public interface JobPostQuery {

    /**
     * 按 id 批量取帖子，忽略不存在的 id。
     *
     * <p>调用方：tasks 3.2.3 `QualityDetectService`（对一批导入的帖子跑三类检测）。
     *
     * <p>约定：**同一个 id 只返回一次**、结果按入参顺序排列。去重放在端口而不是调用方，
     * 是因为「同帖多采」在 AC-08 里本来就该算作一条记录，调用方多传几次不该改变检测结果
     * （否则「5 次采集」会被数成 5 条记录，质量分被凭空拉低）。
     */
    List<PostRecord> findByIds(Collection<Long> postIds);

    /**
     * 按 id 取一条，作为台账回溯链的起点。
     *
     * <p>调用方：tasks 3.2.9 `DqTraceService`（AC-12 的「仍可溯源到原始出处」）。
     */
    Optional<PostRecord> findById(long postId);
}
