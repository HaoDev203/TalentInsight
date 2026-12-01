package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.extract.ExtractRetryCandidate;

import java.util.List;

/**
 * 待补抽行读取端口（tasks 4.4.6 的 `POST /extract/retry` 前置）。
 *
 * <p>取数落在视图 `v_post_pending_extract`（`ti_analysis` 已授 SELECT）。视图已按
 * 「未抽取 且 `extract_next_retry_at <= NOW(3)`」筛过，本端口不再二次过滤——
 * 过滤条件写两处（视图 + Java）时，改视图的人不知道 Java 里还有一份，两边一旦不同步，
 * 表现是「到期的帖子永远不被补抽」而没有任何报错。
 *
 * <p>本端口<b>只读</b>：把状态写回去走 {@link SkillExtractStateWriter}
 * （经 `ti-collection` 的批量回写端点，analysis 对 `job_post` 无写权限）。
 *
 * <p>对应 tasks 3.4.4 的 `ExtractRetryCandidate` 注释里提到的 `PendingExtractReader.dueForRetry`；
 * 原计划 5.7.3 落地，因 4.4.6 的端点必须有数据来源，按「最小前置」提前到 Phase 4。
 */
public interface PendingExtractReader {

    /**
     * 取到期可补抽的行。
     *
     * @param limit 单次上限，必须为正（由调用方夹到 1~500）
     * @return 按 `extract_next_retry_at` 升序；无到期行为空列表
     */
    List<ExtractRetryCandidate> dueForRetry(int limit);
}
