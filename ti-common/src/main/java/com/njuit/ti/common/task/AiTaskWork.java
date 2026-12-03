package com.njuit.ti.common.task;

/**
 * 任务工作体（tasks 5.5.5；plan 5.3.1）。
 *
 * <p>返回值为任务结果，由注册表原样保存，取结果的端点再按各自业务类型解释。
 * 用 {@code Object} 而不是泛型：注册表是跨服务的共享件，若带上业务类型参数，
 * {@code ti-common} 就得认识 analysis 与 governance 的领域对象——那是反向依赖。
 *
 * <p>**允许抛异常**：注册表会把异常原文记进 {@code reason} 并把任务置为
 * {@code FAILED}，不吞、不换成「执行失败」。业务侧的「分析不可用」不是异常——
 * 它是正常返回的三态结论之一，必须走返回值，不能靠抛异常表达（否则前端分不清
 * 「系统坏了」和「数据不够」）。
 */
@FunctionalInterface
public interface AiTaskWork {

    Object run(AiTaskProgress progress) throws Exception;
}
