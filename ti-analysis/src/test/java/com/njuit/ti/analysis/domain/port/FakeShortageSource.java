package com.njuit.ti.analysis.domain.port;

import java.util.ArrayList;
import java.util.List;

/** {@link ShortageSource} 的测试替身：可编排维护状态与下钻行。 */
public final class FakeShortageSource implements ShortageSource {

    private MaintenanceState state = MaintenanceState.READY;
    private int unmappedCount;
    private final List<ShortageRow> rows = new ArrayList<>();

    public FakeShortageSource withState(MaintenanceState state) {
        this.state = state;
        return this;
    }

    public FakeShortageSource withData(int unmappedCount, List<ShortageRow> rows) {
        this.unmappedCount = unmappedCount;
        this.rows.clear();
        this.rows.addAll(rows);
        return this;
    }

    @Override
    public Snapshot load(com.njuit.ti.analysis.domain.repository.MetricFilter filter) {
        return new Snapshot(state, unmappedCount, rows);
    }
}
