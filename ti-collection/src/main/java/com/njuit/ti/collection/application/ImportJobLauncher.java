package com.njuit.ti.collection.application;

/**
 * 解析编排的启动入口（plan 5.1 异步口径、5.1.1 解析流水线）。
 *
 * <p><b>抽成接口只为测试隔离</b>：生产实现 `ImportJobRunner` 需要文件存储与只读目录（`@Profile("!test")`），
 * 契约测试的上下文里没有这些 bean；`ImportTaskController` 用 `ObjectProvider` 取它，
 * 取不到就只推进状态、不启动解析——测试断言的状态机行为因此不变。
 *
 * <p>**不用 `@ConditionalOnBean` 做这个开关**：它在组件扫描期求值、早于数据源自动配置，
 * 表现为「单测全绿、真机整体不装配」（`ti-analysis` 曾因此不写 `ai_call_log`）。
 */
public interface ImportJobLauncher {

    /**
     * 把已进入「校验中」的任务提交给解析流水线。
     *
     * @param taskId              已推进到「校验中」的任务
     * @param enterpriseProvince  企业所在省份（31 省级行政区之一，D-36）：导入时对未建档企业
     *                            按「省份 + 城市」建档，省份只能由人工在映射环节给出——
     *                            模板没有省份列，猜一个省等于伪造溯源（P-42 裁决）
     * @throws com.njuit.ti.common.exception.BusinessException 队列已满时显式失败（不静默丢弃）
     */
    void launch(long taskId, String enterpriseProvince);
}
