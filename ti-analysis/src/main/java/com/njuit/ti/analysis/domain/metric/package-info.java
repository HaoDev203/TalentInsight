/**
 * 指标计算领域（plan §5.4、BI-11 / BI-12）。
 *
 * <p>本包只表达<b>口径</b>：指标编码、指标值、变化类型、计数单位与自然月。
 * 不含任何持久化痕迹（无 {@code @TableName} / {@code @Mapper} / {@code IService}），
 * 遵守 plan 2.6 结构约束 S-03 与 ArchUnit 的「domain 无持久化痕迹」规则。</p>
 *
 * <p>指标值不落库（DC-08，plan :569）：同比、环比、PP、热度分、质量分五类只经
 * {@code MetricValue} 在内存/接口间传递。</p>
 */
package com.njuit.ti.analysis.domain.metric;
