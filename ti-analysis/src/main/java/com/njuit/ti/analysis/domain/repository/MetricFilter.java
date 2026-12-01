package com.njuit.ti.analysis.domain.repository;

import com.njuit.ti.analysis.domain.metric.MonthPeriod;

/**
 * 指标查询的筛选条件（五维组合，REQ-10；AC-13 的「区域 + 岗位 + 时间」是其中一组）。
 *
 * <p>**时间窗必填且校验先后**：tasks 3.3.1 的判据是「时间窗缺省时拒绝全量查询，抛 40001，
 * 不默认全年」。把这条约束放进类型，调用方就构造不出「没有时间窗」的过滤器——
 * 校验放在 service 里，第一个新写的 service 就会忘；放在类型里，忘不了。
 *
 * <p>其余五维为可空：企业 / 岗位 / 技能各一个 id，区域拆省、市两级（REQ-11 支持两级下钻）。
 * 空表示「不限」，与「筛了一个不存在的值」是两件事——后者由 SQL 自然返回空集，
 * 不需要在类型上区分，但**聚合结果不得因此退化成 0**（BI-12）。
 *
 * <p>对应 tasks 2.5.1（端口入参）与 3.3.6（`MetricFilter` 的落点）。
 *
 * @param from         起始月（含），不可为空
 * @param to           结束月（含），不可为空且不早于 {@code from}
 * @param province     省，可空 = 不限
 * @param city         市，可空 = 不限
 * @param enterpriseId 企业，可空 = 不限
 * @param stdPositionId 标准岗位，可空 = 不限
 * @param skillTagId   技能标签，可空 = 不限
 */
public record MetricFilter(MonthPeriod from, MonthPeriod to, String province, String city,
                           Long enterpriseId, Long stdPositionId, Long skillTagId) {

    public MetricFilter {
        if (from == null || to == null) {
            throw new IllegalArgumentException("时间窗必填：缺省时不得退化为全量查询（AC-13、tasks 3.3.1）");
        }
        if (from.startDate().isAfter(to.startDate())) {
            throw new IllegalArgumentException("起始月不能晚于结束月：" + from + " > " + to);
        }
        province = trimToNull(province);
        city = trimToNull(city);
        requirePositiveOrNull(enterpriseId, "企业");
        requirePositiveOrNull(stdPositionId, "标准岗位");
        requirePositiveOrNull(skillTagId, "技能标签");
    }

    /** 只按时间窗筛选（其余维度不限）。 */
    public static MetricFilter within(MonthPeriod from, MonthPeriod to) {
        return new MetricFilter(from, to, null, null, null, null, null);
    }

    private static void requirePositiveOrNull(Long id, String name) {
        if (id != null && id <= 0) {
            throw new IllegalArgumentException(name + "标识必须为正数：" + id);
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
