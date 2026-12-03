package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.extract.ExtractRetryCandidate;

import java.time.Instant;
import java.util.List;

/**
 * 待抽取行读取端口（tasks 5.7.3）。
 *
 * <p><b>首抽与补抽 deliberately 分成两个方法</b>：首抽谓词是
 * {@code skill_extract_state='未抽取' AND extract_retry_count=0}，补抽谓词是
 * {@code extract_retry_count BETWEEN 1 AND 4 AND extract_next_retry_at <= now}。
 * 合成一个 {@code query(state, ...)} 会把 retry_count 边界藏进参数里，调用方一不小心
 * 就让首抽捞走补施行，或让补抽重复处理从未失败过的帖子。
 *
 * <p>本端口只读 {@code v_post_pending_extract}；状态回写走
 * {@link SkillExtractStateWriter}（analysis 对 job_post 无写权限）。
 */
public interface PendingExtractReader {

    /** 首抽：只取从未抽取过的行，单次最多 limit 条。 */
    List<ExtractRetryCandidate> nextBatch(int limit);

    /** 补抽：只取已失败 1~4 次且到期的行；now 由调用方 Clock 提供，测试不 sleep。 */
    List<ExtractRetryCandidate> dueForRetry(int limit, Instant now);
}
