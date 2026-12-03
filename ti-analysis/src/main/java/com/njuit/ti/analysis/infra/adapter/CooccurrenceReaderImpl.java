package com.njuit.ti.analysis.infra.adapter;

import com.njuit.ti.analysis.domain.port.CooccurrenceReader;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.infra.mapper.AnalysisQueryMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/**
 * 单技能共现 Top N（D-31，post_skill_tag 自连接）。
 *
 * <p>支持度 = 共现帖数 ÷ 该技能帖数，分母为 0 时返回空列表（不是 0）。
 * <b>本期未按 {@code MetricFilter} 的时间窗过滤</b>：时间列在 v_post_for_analysis 上，
 * 需要再 join 一次视图；该缺口已在 tasks.md 登记，属 5.x 接入范围。
 */
@Profile("!test")
@Repository
public class CooccurrenceReaderImpl implements CooccurrenceReader {

    private final AnalysisQueryMapper mapper;

    public CooccurrenceReaderImpl(AnalysisQueryMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<Cooccurrence> topFor(long tagId, MetricFilter filter, int topN) {
        if (topN <= 0) {
            throw new IllegalArgumentException("Top N 必须为正：" + topN);
        }
        long total = mapper.postsWithTag(tagId);
        if (total == 0) {
            return List.of();
        }
        return mapper.cooccurrence(tagId, topN).stream()
                .map(row -> toCooccurrence(row, total))
                .toList();
    }

    private Cooccurrence toCooccurrence(Map<String, Object> row, long total) {
        long count = SqlValues.num(row, "co_count");
        double support = Math.min(1.0, (double) count / total);
        return new Cooccurrence(SqlValues.num(row, "tag_id"), SqlValues.str(row, "tag_name"),
                (int) count, support);
    }
}
