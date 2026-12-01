package com.njuit.ti.analysis.domain.repository;

import com.njuit.ti.analysis.domain.MonthlyDemand;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;

import java.util.List;

/**
 * 月度需求仓储端口（`mth_demand` 聚合根；spec B.5、BI-03、ARCH-AD-04）。
 *
 * <p>只两个方法，都服务 tasks 3.3.16 的重算任务：**按月整体替换**、**按月读回比对**。
 *
 * <p>**为什么是 `replaceMonth` 而不是 `saveAll`**：物化是「同月先删后插、同一事务」，
 * 且重跑必须幂等（3.3.16 判据）。若只给 `saveAll`，调用方要自己先调 delete 再 insert，
 * 中间任何一步失败都会留下「删了还没插」的空月份——那个月份的所有指标会静默变成
 * 「无数据」，而看板上呈现为「本月没有招聘」，比报错危险得多。
 *
 * <p>**为什么没有 `findAll` / 分页**：本表是分析侧中间聚合，读它的是指标取数
 * （走 {@link MetricQueryRepository} 的视图口径），不是界面列表。
 *
 * <p>对应 tasks 2.5.1。
 */
public interface MonthlyDemandRepository {

    /**
     * 用给定批次整体替换某月的物化结果（先删后插，调用方保证同一事务）。
     *
     * <p>调用方：tasks 3.3.16 `MonthlyDemandRebuildService`。
     *
     * @param month   统计月份
     * @param demands 该月全量结果，空列表表示「该月确无数据」（会清空该月，不是「跳过」）
     */
    void replaceMonth(MonthPeriod month, List<MonthlyDemand> demands);

    /**
     * 按月读回物化结果，用于 3.3.15 的「与视图聚合逐条对拍」（行数与每行人数）。
     *
     * <p>调用方：tasks 3.3.15 `MonthlyDemandRebuildServiceTest`（经服务读回）、
     * 5.8.x 集成回归。
     */
    List<MonthlyDemand> findByMonth(MonthPeriod month);
}
