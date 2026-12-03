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
     * 显式失败：按 tagIds 动态 IN 聚合帖子去重数需要 {@code <script>} SQL，属 5.x 接入范围。
     * LLM 客户端当前是「不可用」占位，{@code CurriculumGapAnalyzer} 在解析前就返回 UNAVAILABLE，
     * 本方法不会被调用；真接入 T-06 前必须先补上这里。
     */
    @Override
    public TagSupport supportOf(Collection<Long> tagIds, MetricFilter filter) {
        throw new UnsupportedOperationException(
                "课程缺口的岗位数/企业数回填尚未接入（tasks 5.1.3 缺口）：需按 tagIds 动态聚合去重帖数");
    }
}
