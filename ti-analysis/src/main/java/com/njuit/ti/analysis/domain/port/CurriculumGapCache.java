package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.gap.CurriculumGapResult;

import java.time.Duration;
import java.util.Optional;

/**
 * 课程缺口结论的缓存端口（tasks 3.11.2 判据⑤；spec :480、plan 6.2）。
 *
 * <p><b>为什么必须缓存而不是落库：</b>结论是派生值（DC-08）——它没有生命周期、没有人工作出的状态，
 * 随时可由同一批数据重算。spec :480 明写「结论不持久化，按筛选条件实时计算并可缓存；
 * 缓存键须含数据版本，数据变更后旧结论不得复用」。db-design §6.2.4 已论证硬塞
 * {@code course_update_suggestion} 也不成立（其 {@code course_id} NOT NULL，而缺口恰指「本校没有这门课」）。
 *
 * <p><b>为什么不复用 {@link MetricCache}：</b>后者只装 {@link com.njuit.ti.analysis.domain.metric.MetricValue}
 * （单个可展示数值），装不下 {@link CurriculumGapResult}（三态 + 方向数组 + 诊断计数）。
 * 为一个类型改另一个类型的泛型参数，会让看板缓存的键空间与缺口结论混在一起，失效时互相波及。
 *
 * <p><b>不可用态不进缓存：</b>模型不可用是瞬时故障，缓存它等于把一次超时放大成 TTL 内的持续不可用。
 * 只缓存「正常」与「依据不足」——这两者只随数据版本变化，与模型是否在线无关。
 */
public interface CurriculumGapCache {

    /**
     * 读缓存。
     *
     * @param key 完整键（含筛选条件与数据版本，见 {@code CurriculumGapAnalyzer#cacheKey}）
     */
    Optional<CurriculumGapResult> get(String key);

    /**
     * 写缓存。
     *
     * @param ttl 存活时间，必须为正——没有 TTL 的缓存会在数据变更后长期返回旧结论
     */
    void put(String key, CurriculumGapResult value, Duration ttl);
}
