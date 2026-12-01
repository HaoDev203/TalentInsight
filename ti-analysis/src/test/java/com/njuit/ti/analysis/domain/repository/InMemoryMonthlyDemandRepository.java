package com.njuit.ti.analysis.domain.repository;

import com.njuit.ti.analysis.domain.MonthlyDemand;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link MonthlyDemandRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>`replaceMonth` 复刻「同月先删后插」：整体替换而不是合并，所以重跑幂等
 * （同一批数据替换两次，结果仍是一批）。若替身做成合并，3.3.15 的「同月重跑幂等」
 * 用例在内存里永远通过，到真库才暴露重复行。
 *
 * <p>唯一键 `uk_mth_key (enterprise_id, std_position_id, stat_month)` 在批内校验：
 * 同一批里出现同一 (企业, 岗位) 直接拒——那是物化 SQL 的 GROUP BY 漏了维度，
 * 放行会让该月人数翻倍。
 */
public final class InMemoryMonthlyDemandRepository implements MonthlyDemandRepository {

    private final Map<MonthPeriod, List<MonthlyDemand>> rows = new LinkedHashMap<>();
    private long sequence = 0;

    @Override
    public void replaceMonth(MonthPeriod month, List<MonthlyDemand> demands) {
        if (month == null) {
            throw new IllegalArgumentException("统计月份不能为空");
        }
        if (demands == null) {
            throw new IllegalArgumentException("物化结果不能为空（无需物化时传空列表）");
        }
        List<MonthlyDemand> replaced = new ArrayList<>(demands.size());
        Map<String, Boolean> keys = new LinkedHashMap<>();
        for (MonthlyDemand demand : demands) {
            if (demand == null) {
                throw new IllegalArgumentException("月度需求不能为 null");
            }
            if (!month.equals(demand.statMonth())) {
                throw new IllegalArgumentException("批次内混入了别的月份：" + demand.statMonth());
            }
            String key = demand.enterpriseId() + "#" + demand.stdPositionId();
            if (keys.put(key, Boolean.TRUE) != null) {
                throw new IllegalArgumentException(
                        "同月同企业同岗位出现两行（UK-21），物化 SQL 的 GROUP BY 可能漏维度：" + key);
            }
            replaced.add(demand.id() == null ? withId(demand, ++sequence) : demand);
        }
        rows.put(month, replaced);
    }

    @Override
    public List<MonthlyDemand> findByMonth(MonthPeriod month) {
        return List.copyOf(rows.getOrDefault(month, List.of()));
    }

    /** 全部月份的行数，供用例断言「其余月份未受影响」。 */
    public int monthCount() {
        return rows.size();
    }

    /** 清空已物化的月份与自增序号（测试类之间共享同一单例，必须能复位）。 */
    public InMemoryMonthlyDemandRepository clear() {
        rows.clear();
        sequence = 0;
        return this;
    }

    private static MonthlyDemand withId(MonthlyDemand d, long id) {
        return new MonthlyDemand(id, d.enterpriseId(), d.stdPositionId(), d.statMonth(),
                d.headcount(), d.headcountState(), d.validPostCount(), d.validityState(),
                d.calcBatchNo(), d.computedAt());
    }
}
