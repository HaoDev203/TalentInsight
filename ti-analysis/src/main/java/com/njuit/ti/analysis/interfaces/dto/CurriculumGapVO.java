package com.njuit.ti.analysis.interfaces.dto;

import java.util.List;

/**
 * 课程缺口分析响应（`GET /api/v1/analysis/curriculum-gap`；plan 6.2；tasks 3.11.2）。
 *
 * <p><b>三态都走 200</b>：{@code status} 取 {@code 正常 / 依据不足 / 分析不可用}——
 * 它们是业务状态而非请求失败（plan 6.2 明写「不走 5xx」，BI-09、BI-12）。
 *
 * <p><b>{@code basis} 是「依据不足」时的解释材料</b>：AC-34 要求「说明缺失项」，
 * 只说一句「依据不足」而不给三侧计数，前端无法告诉用户到底缺哪一侧、差多少。
 *
 * @param status 三态标签（中文，与 plan 6.2 逐字一致）
 * @param reason 依据不足/不可用的原因；正常态为 null
 * @param gaps   缺口方向；非正常态恒为空数组
 * @param basis  三侧计数诊断
 */
public record CurriculumGapVO(String status, String reason,
                              List<GapDirectionVO> gaps, BasisVO basis) {

    public CurriculumGapVO {
        gaps = gaps == null ? List.of() : List.copyOf(gaps);
    }

    /**
     * 三侧计数诊断（plan 6.2 的 {@code basis}）。
     *
     * @param hotTagCount      需求侧热度标签数（MET-07 Top N）
     * @param shortageTagCount 需求侧紧缺标签数（MET-02）
     * @param coveredTagCount  供给侧已覆盖标签数（视图 {@code v_course_skill_coverage}）
     */
    public record BasisVO(int hotTagCount, int shortageTagCount, int coveredTagCount) {
    }
}
