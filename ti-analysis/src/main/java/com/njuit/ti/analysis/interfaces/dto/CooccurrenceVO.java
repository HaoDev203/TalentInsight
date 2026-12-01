package com.njuit.ti.analysis.interfaces.dto;

import java.util.List;

/**
 * 单技能共现 Top N 视图（`GET /skills/{tagId}/cooccurrence`；plan 6.2；tasks 3.10.3）。
 *
 * <p>D-31：只支持单技能 Top N，不做 N×N 矩阵，故出参是平铺 items 而非二维表。
 */
public record CooccurrenceVO(Long tagId, List<Item> items) {

    /** @param support 支持度（共现次数 / 该技能出现次数） */
    public record Item(Long tagId, String name, int count, double support) {
    }
}
