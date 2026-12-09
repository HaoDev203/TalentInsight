package com.njuit.ti.analysis.infra.adapter;

import com.njuit.ti.analysis.domain.port.CooccurrenceReader;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.infra.mapper.AnalysisQueryMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/**
 * 单技能共现 Top N（D-31，post_skill_tag 自连接 + 授权视图时间窗）。
 *
 * <p><b>时间窗两条 SQL 都吃</b>（tasks 6.8.7）：分子 {@code cooccurrence} 与分母
 * {@code postsWithTag} 用**同一个** {@link MetricFilter} 的 {@code from}/{@code to}，
 * 都 join {@code v_post_for_analysis}。原实现收下参数不落地，实测两个差异极大的区间
 * 返回逐字节相同的结果——「参数收了不用」比算错更危险，页面显示得完全正常。
 *
 * <p><b>不再 clamp 支持度</b>：原来写 {@code Math.min(1.0, count / total)}，一旦分子分母
 * 口径不同（例如分母漏了时间窗），比值会大于 1 而被压成 100%——页面显示得最正常、数字最错。
 * 现在把「比值越界」当**口径错误**处理：显式抛异常，不静默修正。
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
        if (filter == null) {
            throw new IllegalArgumentException("筛选条件不能为空：时间窗必填（AC-13）");
        }
        String from = filter.from().text();
        String to = filter.to().text();
        Long positionId = filter.stdPositionId();
        long total = mapper.postsWithTag(tagId, from, to, positionId);
        if (total == 0) {
            return List.of();
        }
        return mapper.cooccurrence(tagId, from, to, positionId, topN).stream()
                .map(row -> toCooccurrence(row, total))
                .toList();
    }

    private Cooccurrence toCooccurrence(Map<String, Object> row, long total) {
        long count = SqlValues.num(row, "co_count");
        if (count > total) {
            // 分子分母口径不一致（例如一条 SQL 漏了时间窗/岗位条件），不用 min(1.0) 掩盖
            throw new IllegalStateException(
                    "共现帖数超过该技能帖数，分子分母口径不一致：count=%d, total=%d".formatted(count, total));
        }
        return new Cooccurrence(SqlValues.num(row, "tag_id"), SqlValues.str(row, "tag_name"),
                (int) count, (double) count / total);
    }
}
