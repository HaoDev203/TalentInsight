package com.njuit.ti.analysis.interfaces.dto;

import java.util.List;

/**
 * 月度需求重算结果（`POST /monthly-demands:rebuild`；tasks 4.4.10、TR-07）。
 *
 * <p><b>部分月份失败仍返回 HTTP 200。</b>重算按月份独立提交（TR-07），某月失败不会回滚其他月；
 * 此时请求本身是成功的，失败是**结果的一部分**（`months[].success=false` + `reason`）。
 * 用 5xx 表达会让前端把「3 个月里 1 个月没算成」渲染成整页故障，而正确界面是逐月标红。
 *
 * @param months       逐月结果，顺序与请求区间一致（先旧后新）
 * @param allSucceeded 是否全部成功；{@code false} 时界面应引导看 {@code months} 里的原因
 */
public record RebuildVO(List<MonthVO> months, boolean allSucceeded) {

    public RebuildVO {
        months = List.copyOf(months);
    }

    /**
     * 单月结果。
     *
     * @param skipped 因未归一被跳过的行数（BI-04：跳过要可解释，不能静默少行）
     * @param reason  失败原因；成功时为 {@code null}
     */
    public record MonthVO(String month, boolean success, String reason, int skipped) {
    }
}
