package com.njuit.ti.resource.interfaces.dto;

import java.util.List;

/**
 * 知识技能点覆盖率视图（`GET /coverage`；plan 6.2；tasks 3.10.4）。
 *
 * <p>三字段 `{covered, total, rate}` + 未关联标签数（D-32）+ 未覆盖清单（AC-61、P-28）：
 * 分母固定为全部已维护技能点，未关联标签不进分母但要单列，否则「98.3%」无法解释剩下的 1.7%。
 */
public record CoverageVO(
        int covered,
        int total,
        Double rate,
        int unlinkedCount,
        List<Uncovered> uncovered,
        String reason) {

    public record Uncovered(String kpCode, String kpName) {
    }
}
