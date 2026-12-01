package com.njuit.ti.collection.domain.repository;

import com.njuit.ti.collection.domain.JobPost;
import com.njuit.ti.common.enums.SourceChannel;

import java.util.List;
import java.util.Optional;

/**
 * 发布帖仓储端口（`job_post` 聚合根）。
 *
 * <p>只三个方法，对应 tasks 3.1.8 `PostPersistService` 的三个动作：**判重取既有行**、
 * **整批写入（批事务）**、**逐行重试**。没有「按月份取列表」「按企业聚合」这类查询方法——那些是
 * 分析侧经视图读的（plan 4.1 规则 2），放进本端口等于让采集侧承担统计口径。
 *
 * <p>`findBySourceKey` 的入参是**领域语言**（渠道 + 原始链接 + 外部记录号），
 * 不是 `url_hash`：哈希是存储细节（`uk_post_url` 的列），若端口暴露哈希，
 * 归一算法就被钉在调用方，改一次要连带改所有调用点。传原始值时，实现侧负责
 * 与 `DuplicateJudge` 用同一套归一（2.4.2 的 `PostLevelPolicy`）。
 *
 * <p>`sourceUrl` 与 `externalNo` 至少一个非空（DC-01），两个都为空时端口直接拒——
 * 那是**调用方的编程错误**，不是「查不到」。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface JobPostRepository {

    /**
     * 按来源键查既有帖（用于 AC-08 的「命中即更新而非新增」）。
     *
     * <p>调用方：tasks 3.1.8 `PostPersistService`（判重后走更新）。
     *
     * @throws IllegalArgumentException 渠道为空，或链接与外部记录号同时为空
     */
    Optional<JobPost> findBySourceKey(SourceChannel channel, String sourceUrl, String externalNo);

    /**
     * 新建或覆盖更新（主键为空即新建，实现侧回填 id）。
     *
     * <p>调用方：tasks 3.1.8（入库 / 重采覆盖）、3.1.10（手工补录）。
     */
    JobPost save(JobPost post);

    /**
     * 整批写入，**单事务边界**：任一行失败整批不落地。
     *
     * <p>调用方：tasks 3.1.7/3.1.8 `PostPersistService`（每 500 行一批）。
     *
     * <p>为什么必须是端口方法而不是「服务里循环调 {@code save}」：plan 5.1 要求
     * 「每批 500 行一个事务，批失败降级逐行重试」——事务边界必须能被实现侧（Phase 5 的
     * MyBatis batch）接管；若在服务里循环调单条 {@code save}，一行一事务，
     * 「批失败」这个状态根本不会出现，降级分支也就永远测不到。
     *
     * @return 已保存的聚合（含回填 id），顺序与入参一致
     */
    List<JobPost> saveAll(List<JobPost> posts);

    /**
     * 按主键取聚合。
     *
     * <p>调用方：tasks 4.2.3 的抽取状态回写——报文只带 {@code postId}，
     * 服务端必须按 id 定位那一行才能置状态（不能按来源键回查：回写方拿不到来源键）。
     *
     * <p><b>这条方法从前不在端口里</b>（原注释写「只三个方法」）：回写接口是 plan 6.2 的
     * E-02，落地它就必须能按 id 取行。登记于 tasks §0.1 P-58，端口多一个方法，
     * Phase 5 的 Mapper 就多一条 {@code selectById}——这条是它的消费者，不是预留。
     */
    Optional<JobPost> findById(long postId);
}
