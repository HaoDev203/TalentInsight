package com.njuit.ti.analysis.infra.adapter;

import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.repository.MonthlyDemandSource;
import com.njuit.ti.analysis.infra.mapper.AnalysisQueryMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/** 月度需求聚合取数（v_post_for_analysis，SQL 侧 GROUP BY，不在 Java 里拉明细）。 */
@Profile("!test")
@Repository
public class MonthlyDemandSourceImpl implements MonthlyDemandSource {

    private final AnalysisQueryMapper mapper;

    public MonthlyDemandSourceImpl(AnalysisQueryMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<AggregatedDemand> loadMonth(MonthPeriod month) {
        return mapper.monthlyDemand(month.text()).stream()
                .map(this::toRow)
                .toList();
    }

    private AggregatedDemand toRow(Map<String, Object> row) {
        Long enterpriseId = longOrNull(row, "enterprise_id");
        Long stdPositionId = longOrNull(row, "std_position_id");
        // 未归一的帖 std_position_id 为 NULL：端口要求原样带出，由服务端过滤（BI-04），
        // 不在 SQL 里静默丢弃。
        return new AggregatedDemand(enterpriseId, stdPositionId,
                SqlValues.intOrNull(row, "headcount"),
                (int) SqlValues.num(row, "post_count"));
    }

    private static Long longOrNull(Map<String, Object> row, String key) {
        Object value = SqlValues.raw(row, key);
        return value instanceof Number number ? number.longValue() : null;
    }
}
