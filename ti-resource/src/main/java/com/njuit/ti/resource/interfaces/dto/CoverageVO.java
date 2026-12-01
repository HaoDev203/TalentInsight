package com.njuit.ti.resource.interfaces.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 知识技能点覆盖率视图（`GET /coverage`；plan 6.2；tasks 3.10.4）。
 *
 * <p>三字段 `{covered, total, rate}` + 未关联标签数（D-32）+ 未覆盖清单（AC-61、P-28）：
 * 分母固定为全部已维护技能点，未关联标签不进分母但要单列，否则「98.3%」无法解释剩下的 1.7%。
 *
 * <p>示例值取 <b>AC-61</b> 的验收数据：已维护 120 个技能点、其中 118 个已关联至少 1 个可下载案例
 * → 98.3%，未覆盖清单列出剩下 2 个。**不用 100% 做示例**——AC-61 恰恰是「不满覆盖」的场景，
 * 拿满分当示例会让「未覆盖清单」这个字段看起来永远为空。
 */
public record CoverageVO(
        @Schema(description = "已关联至少 1 个可下载案例的技能点数", example = "118")
        int covered,
        @Schema(description = "全部已维护的技能点数（分母）", example = "120")
        int total,
        @Schema(description = "覆盖率百分数（0~100，恒等于 covered÷total×100）", example = "98.3")
        Double rate,
        @Schema(description = "未关联任何课程技能标签的技能点数；不进分母但必须单列", example = "0")
        int unlinkedCount,
        List<Uncovered> uncovered,
        @Schema(description = "不可计算时的原因；可计算时为 null", example = "null")
        String reason) {

    public record Uncovered(String kpCode, String kpName) {
    }
}
