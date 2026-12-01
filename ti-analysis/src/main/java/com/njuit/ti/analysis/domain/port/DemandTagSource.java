package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.gap.DemandSnapshot;
import com.njuit.ti.analysis.domain.repository.MetricFilter;

import java.util.Collection;

/**
 * 课程缺口分析的需求侧取数端口（tasks 3.11.2；REQ-27、AC-33）。
 *
 * <p><b>两件事合成一个端口，因为它们同源于 {@code post_skill_tag}：</b>
 * ① {@link #loadDemand} 取热度 Top N 与紧缺标签（口径来自 MET-07 / MET-02，本端口不重算）；
 * ② {@link #supportOf} 按标签集合聚合「支撑岗位数 / 企业数」，正是 T-06 输出<b>拒绝接受模型数字</b>
 * 后由后端回填的那两个数（ai-prompts §6.5 第 3 条）。拆成两个端口会让「同一批标签的两次查询」
 * 落到不同实现里，而它们必须来自同一次数据快照，否则回填的岗位数与生成时的热度口径不是同一时刻。
 *
 * <p><b>为什么 {@code supportOf} 收「集合」而不是逐个标签：</b>一个缺口方向通常含多个标签，
 * 若按标签分别取数再相加，同时带两个标签的帖子会被计两次，岗位数虚高且无人看得出。
 * 端口因此以「标签集合」为单位做<b>帖子去重</b>，一个方向一次查询（方向最多 8 个）。
 *
 * <p><b>为什么不复用既有端口：</b>{@code MetricQueryRepository.loadSkillMetrics} 返回
 * {@code SkillMetric(name, frequency, ...)}——<b>没有 tagId</b>，无法做 T-06 第 1 条校验的
 * 「tagIds ⊆ 输入集合」；{@code ShortageSource.ShortageRow} 是帖子级下钻行（带 postId/evidence），
 * 不是标签级聚合。二者都缺「标签 id → 聚合数」这一层，故新增本端口。
 *
 * <p><b>口径唯一（BI-11）：</b>{@link #supportOf} 返回的岗位数与企业数必须与 MET-09 岗位明细同源，
 * 实现侧应复用 {@code v_post_for_analysis} 的同一聚合表达式，不得另写一条「看起来一样」的 SQL。
 * 这属于 Phase 5 适配器的职责，端口只锁语义。
 */
public interface DemandTagSource {

    /**
     * 读取需求侧标签快照。
     *
     * @param filter 时间 + 区域筛选（AC-33 的「筛选范围内」）
     * @param topN   热度标签取前 N 条（plan 6.2 默认 50），必须为正
     */
    DemandSnapshot loadDemand(MetricFilter filter, int topN);

    /**
     * 按标签集合聚合支撑岗位数与企业数（<b>帖子去重</b>：同一帖命中多个标签只计一次）。
     *
     * @param tagIds 缺口方向用到的标签 id，必须非空
     * @param filter 与 {@link #loadDemand} 相同的筛选条件，保证口径一致
     * @return 支撑数；0 是真实值（该方向在筛选范围内确实没有岗位），不是「不可计算」
     */
    TagSupport supportOf(Collection<Long> tagIds, MetricFilter filter);

    /**
     * 单个方向的支撑数。
     *
     * @param postCount       支撑岗位数（帖子去重后）
     * @param enterpriseCount 支撑企业数（企业去重后）
     */
    record TagSupport(long postCount, long enterpriseCount) {

        public TagSupport {
            if (postCount < 0) {
                throw new IllegalArgumentException("支撑岗位数不能为负：" + postCount);
            }
            if (enterpriseCount < 0) {
                throw new IllegalArgumentException("支撑企业数不能为负：" + enterpriseCount);
            }
        }
    }
}
