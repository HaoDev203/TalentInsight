package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.repository.MetricFilter;

import java.util.List;

/**
 * 单技能的共现 Top N 取数端口（D-31：本期不做全量 N×N 矩阵）。
 *
 * <p>入参只有一个 {@code tagId}——端口类型上就不允许「全技能两两组合」的调用形态；
 * 返回行已带支持度，支持度口径由 SQL 侧按「共现帖数 ÷ 该技能帖数」计算。
 */
public interface CooccurrenceReader {

    /**
     * @param tagId  被分析的技能
     * @param filter 时间与维度筛选
     * @param topN   返回条数上限，必须为正
     */
    List<Cooccurrence> topFor(long tagId, MetricFilter filter, int topN);

    /** @param support 支持度，0~1（80/200 = 0.4） */
    record Cooccurrence(long tagId, String name, int count, double support) {
        public Cooccurrence {
            if (support < 0 || support > 1) {
                throw new IllegalArgumentException("支持度必须在 0~1：" + support);
            }
        }
    }
}
