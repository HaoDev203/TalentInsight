package com.njuit.ti.common.task;

/**
 * AI 任务的执行态（tasks 5.5.5；plan 5.3.1、D-38）。
 *
 * <p><b>与业务三态不是一回事。</b>本枚举回答「这次执行跑完没有」；
 * 业务结论（如课程缺口的正常 / 依据不足 / 分析不可用）在任务的 {@code result} 里，
 * 由各自的 VO 承载。把两者合并会出两种错：把「分析不可用」折成任务失败 → 前端当故障弹窗；
 * 折成任务成功 → 页面以为拿到了结论却读到空。
 */
public enum AiTaskStatus {

    /** 已登记、尚未被线程池取走。 */
    QUEUED,

    /** 已被取走，正在执行。 */
    RUNNING,

    /** 执行结束且工作体正常返回。注意：不代表业务结论为「正常」。 */
    SUCCESS,

    /** 执行抛异常。{@code reason} 保留异常原文，不换成「执行失败」。 */
    FAILED;

    public boolean isTerminal() {
        return this == SUCCESS || this == FAILED;
    }
}
