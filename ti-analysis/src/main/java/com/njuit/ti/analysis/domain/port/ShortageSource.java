package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.repository.MetricFilter;

import java.util.List;

/**
 * 紧缺口径的只读取数端口（SCN-03/04、REQ-38、AC-46、OI-09）。
 *
 * <p>「紧缺」在这里只表示**筛选范围内未映射的外部标签数**（BI-10），不是阈值分级，
 * 更不是 D-23 已移出的紧缺指数。维护状态由取数侧带出：课程标签或映射关系没维护时，
 * 空列表的含义是「没数据」而不是「没缺口」，必须显式区分。
 */
public interface ShortageSource {

    /** 维护状态：只有 READY 时数量才有统计意义。 */
    enum MaintenanceState {
        READY,
        NO_COURSE_TAGS,
        NO_MAPPING_RULES
    }

    /**
     * @param row 下钻行，带原文片段与帖子 id（AC-46 的可追溯要求）
     */
    record ShortageRow(long tagId, String tagName, long postId, String evidence) {
    }

    record Snapshot(MaintenanceState state, int unmappedCount, List<ShortageRow> rows) {
        public Snapshot {
            rows = rows == null ? List.of() : List.copyOf(rows);
        }
    }

    Snapshot load(MetricFilter filter);
}
