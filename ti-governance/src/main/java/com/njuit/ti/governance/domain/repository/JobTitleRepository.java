package com.njuit.ti.governance.domain.repository;

import com.njuit.ti.common.enums.NormalizeMode;
import com.njuit.ti.governance.domain.JobTitle;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 企业职位名仓储端口（`job_title` 聚合根；spec SCN-02）。
 *
 * <p>四个动作里只有三个方法：待归一队列、按 id 取、**条件确认**。没有「直接置
 * `std_position_id`」的普通 update——tasks 3.2.2 的判据要求「确认走条件更新
 * （`WHERE std_position_id IS NULL`）、已归一重复确认返回 40901」，条件不放进
 * 端口就只能靠调用方先查后写，那中间有窗口：两个管理员同时确认同一条时，
 * 后到的会静默覆盖前者的选择，而两人的`normalized_by` 只留一个。
 *
 * <p>故确认方法的返回值是 **boolean**：true = 本次真正写入，false = 已被别人归一。
 * 让调用方自己判，比端口抛异常更贴近 SQL 的 `affectedRows`，也让 3.2.2 能按
 * 「false → 40901」显式翻译。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface JobTitleRepository {

    /**
     * 待归一队列（`std_position_id IS NULL`），按 `ix_jt_std` 走 range 扫描。
     *
     * <p>调用方：tasks 3.2.1 `NormalizeService`（50 条新职位进待归一区并带建议）、
     * tasks 4.3.2 `NormalizeController`（列表页的 `page/size/keyword`）。
     *
     * <p><b>筛选与分页下推到端口，不在应用层过滤。</b>`keyword` 若在取回一页之后再过滤，
     * 第 2 页会莫名其妙地空掉（第 1 页的 20 条里只有 3 条命中，而库里另有 50 条命中没被取到）；
     * `total` 若用 `items.size()` 顶替，翻页器永远只显示一页。
     *
     * @param keyword 职位名称模糊匹配词；{@code null}/空白表示不筛选
     * @param offset  跳过行数，{@code >= 0}
     * @param limit   本页最多行数，必须为正
     */
    PageSlice<JobTitle> findPendingNormalize(String keyword, int offset, int limit);

    /**
     * 按 id 取聚合。
     *
     * <p>调用方：tasks 3.2.2（确认前读取、改选时校验当前归属）。
     */
    Optional<JobTitle> findById(long titleId);

    /**
     * 条件确认归一：仅当该行仍未被归一才写入，并同时落 `mode / operator / at` 三个留痕字段。
     *
     * <p>调用方：tasks 3.2.2 `NormalizeService`。
     *
     * @return true = 本次写入成功；false = 已被归一（调用方翻译成 40901）
     */
    boolean confirmNormalization(long titleId, long stdPositionId, NormalizeMode mode,
                                 long operatorId, LocalDateTime at);
}
