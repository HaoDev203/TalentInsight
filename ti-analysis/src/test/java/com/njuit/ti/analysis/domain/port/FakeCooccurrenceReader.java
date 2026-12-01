package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.repository.MetricFilter;

import java.util.ArrayList;
import java.util.List;

/** {@link CooccurrenceReader} 的测试替身：记录入参并按要求返回 Top N 切片。 */
public final class FakeCooccurrenceReader implements CooccurrenceReader {

    private final List<Cooccurrence> rows = new ArrayList<>();
    private Long lastTagId;
    private Integer lastTopN;

    public FakeCooccurrenceReader withRows(List<Cooccurrence> rows) {
        this.rows.clear();
        this.rows.addAll(rows);
        return this;
    }

    @Override
    public List<Cooccurrence> topFor(long tagId, MetricFilter filter, int topN) {
        lastTagId = tagId;
        lastTopN = topN;
        return rows.stream().limit(topN).toList();
    }

    public Long lastTagId() {
        return lastTagId;
    }

    public Integer lastTopN() {
        return lastTopN;
    }
}
