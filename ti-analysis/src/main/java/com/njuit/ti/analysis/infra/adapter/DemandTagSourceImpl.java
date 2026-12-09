package com.njuit.ti.analysis.infra.adapter;

import com.njuit.ti.analysis.domain.gap.DemandSnapshot;
import com.njuit.ti.analysis.domain.port.DemandTagSource;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.infra.mapper.AnalysisQueryMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 课程缺口的需求侧取数（tasks 5.1.3）。
 *
 * <p><b>hotTags 本期为空，不是「没数据」而是「口径没接入」</b>：MET-07 热度分需要频次、
 * 薪资溢价、增速三项，后两项要 job_post 薪资列与历史月度序列，当前授权视图没有。
 * 填一个只有频次拼出来的 heat 就是编造 0~100 分，故不产出热标签。
 * shortageTags 来自 skill_tag 的「外部标签且未映射」，是真实计数。
 * 结论会因此落到「依据不足」（AC-34），这是设计里已被覆盖的三态之一，不是失败。
 */
@Profile("!test")
@Repository
public class DemandTagSourceImpl implements DemandTagSource {

    private final AnalysisQueryMapper mapper;
    private final Clock clock;

    public DemandTagSourceImpl(AnalysisQueryMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    @Override
    public DemandSnapshot loadDemand(MetricFilter filter, int topN) {
        if (topN <= 0) {
            throw new IllegalArgumentException("Top N 必须为正：" + topN);
        }
        List<DemandSnapshot.ShortageTag> shortage = mapper.unmappedTags().stream()
                .map(row -> new DemandSnapshot.ShortageTag(
                        SqlValues.num(row, "id"), SqlValues.str(row, "name")))
                .toList();
        return new DemandSnapshot(List.of(), shortage, "skill_tag@" + clock.instant());
    }

    /**
     * 按标签集合聚合支撑岗位数与企业数（tasks 3.11.3；BI-11）。
     *
     * <p><b>去重由 SQL 的 {@code COUNT(DISTINCT)} 保证，不是在这里加总</b>：一条帖带两个标签，
     * JOIN 后是两行；先按标签取数再相加会把同一岗位数两遍，而这种虚高在页面上完全看不出来。
     *
     * <p><b>空集合显式拒绝，不返回 0。</b>0 是「该方向在筛选范围内确实没有岗位」的真实值（端口注释），
     * 传空集合是调用方的错（{@code parseGaps} 已先丢弃 {@code tagIds} 为空的方向）；
     * 若在此返回 0，一个本该报错的情形会静默变成一条「有方向但零支撑」的结论。
     *
     * <p><b>不叠 {@code filter.skillTagId()}</b>：那是「只看某个标签」，与「这个方向整体有多少岗位」
     * 是两个问题；叠加会退化成交集。时间窗与 {@code enterpriseId / stdPositionId} 照常生效。
     */
    @Override
    public TagSupport supportOf(Collection<Long> tagIds, MetricFilter filter) {
        if (tagIds == null || tagIds.isEmpty()) {
            throw new IllegalArgumentException("缺口方向至少需要一个标签，空集合不查库");
        }
        Map<String, Object> row = mapper.gapSupport(
                filter.from().text(), filter.to().text(),
                filter.enterpriseId(), filter.stdPositionId(),
                tagIds);
        // 聚合查询恒返回一行；COUNT(DISTINCT) 无匹配时给 0 而不是 NULL，故 0 可直接当真实值用。
        return new TagSupport(SqlValues.num(row, "post_count"),
                SqlValues.num(row, "enterprise_count"));
    }
}
