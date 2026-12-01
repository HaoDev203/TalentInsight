package com.njuit.ti.analysis.interfaces.dto;

import java.util.List;

/**
 * 补抽受理结果（`POST /extract/retry`；tasks 4.4.6）。
 *
 * <p><b>返回受理，不返回抽取结果</b>（4.4.5 判据）：一次请求内抽取跑不完，
 * 硬等只能把接口设成分钟级超时，而超时那一刻前端分不清「还在跑」与「已经挂了」。
 * 所以这里只说三件事：读到多少、受理多少、回写有没失败。
 *
 * @param readCount     读到的到期行数（含被 `ExtractRetryService` 跳过的——不可重试或已满 5 次）
 * @param acceptedCount 本次受理条数；为 0 表示没有可补抽的行，不是失败
 * @param batches       状态回写切了几批；无变更时为 0
 * @param failedBatches 回写失败批号；非空时界面应提示「部分状态未回写，需人工重放」
 */
public record ExtractRetryVO(int readCount, int acceptedCount, int batches, List<Integer> failedBatches) {

    public ExtractRetryVO {
        failedBatches = List.copyOf(failedBatches);
    }
}
