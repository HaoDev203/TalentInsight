package com.njuit.ti.analysis.domain.gap;

import java.util.List;
import java.util.Objects;

/**
 * 课程缺口分析的结论（plan 6.2 的 {@code GET /analysis/curriculum-gap} 出参；tasks 3.11.1/3.11.2）。
 *
 * <p><b>三态与内容的一致性由构造器守住</b>：{@link GapStatus#NORMAL} 才可带非空 {@code gaps}；
 * {@link GapStatus#INSUFFICIENT} 与 {@link GapStatus#UNAVAILABLE} 必须 {@code gaps} 为空且
 * {@code reason} 非空。这样「空数组冒充无缺口」（BI-12 的反面）在类型层就构造不出来。
 *
 * <p><b>{@code basis} 是三态之外的诊断信息</b>：即使结论为「依据不足」，也要能回答
 * 「哪一侧不足、差多少」。plan 6.2 的出参含 {@code basis{hotTagCount, shortageTagCount, coveredTagCount}}，
 * 前端据此在整屏里说明缺什么（AC-34 要求「说明缺失项」，不是只给一句话）。
 *
 * @param status 三态结论
 * @param reason 依据不足/不可用的原因；正常态为 null
 * @param gaps   缺口方向；仅正常态可能非空
 * @param basis  三侧计数诊断（需求热标签 / 紧缺标签 / 已覆盖标签）
 */
public record CurriculumGapResult(GapStatus status,
                                  String reason,
                                  List<GapDirection> gaps,
                                  Basis basis) {

    public CurriculumGapResult {
        Objects.requireNonNull(status, "分析结论状态不能为空");
        Objects.requireNonNull(basis, "诊断计数不能为空");
        gaps = gaps == null ? List.of() : List.copyOf(gaps);

        if (status == GapStatus.NORMAL) {
            if (reason != null) {
                throw new IllegalArgumentException("正常态不携带失败原因");
            }
        } else {
            if (!gaps.isEmpty()) {
                throw new IllegalArgumentException(
                        status.label() + "时不得返回缺口方向（不得以空结论伪装成分析成功）");
            }
            if (reason == null || reason.isBlank()) {
                throw new IllegalArgumentException(status.label() + "时必须说明原因（BI-12）");
            }
        }
    }

    /**
     * 三侧计数诊断（plan 6.2 的 {@code basis}）。
     *
     * @param hotTagCount      需求侧热度标签数（MET-07 Top N）
     * @param shortageTagCount 需求侧紧缺标签数（MET-02）
     * @param coveredTagCount  供给侧已覆盖标签数（视图 {@code v_course_skill_coverage}）
     */
    public record Basis(int hotTagCount, int shortageTagCount, int coveredTagCount) {

        public Basis {
            requireNonNegative(hotTagCount, "热度标签数");
            requireNonNegative(shortageTagCount, "紧缺标签数");
            requireNonNegative(coveredTagCount, "已覆盖标签数");
        }

        /** 需求侧可归纳的标签合计（热标签 + 紧缺标签，二者取并集后去重由服务层负责）。 */
        public int demandTotal() {
            return hotTagCount + shortageTagCount;
        }

        private static void requireNonNegative(int value, String what) {
            if (value < 0) {
                throw new IllegalArgumentException(what + "不能为负: " + value);
            }
        }
    }

    /** 正常态结论。 */
    public static CurriculumGapResult normal(List<GapDirection> gaps, Basis basis) {
        return new CurriculumGapResult(GapStatus.NORMAL, null, gaps, basis);
    }

    /** 依据不足态：{@code gaps} 必须为空，原因点名缺什么。 */
    public static CurriculumGapResult insufficient(String reason, Basis basis) {
        return new CurriculumGapResult(GapStatus.INSUFFICIENT, reason, List.of(), basis);
    }

    /** 分析不可用态：{@code gaps} 必须为空。 */
    public static CurriculumGapResult unavailable(String reason, Basis basis) {
        return new CurriculumGapResult(GapStatus.UNAVAILABLE, reason, List.of(), basis);
    }
}
