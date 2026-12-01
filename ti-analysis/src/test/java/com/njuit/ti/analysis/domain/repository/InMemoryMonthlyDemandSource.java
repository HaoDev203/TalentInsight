package com.njuit.ti.analysis.domain.repository;

import com.njuit.ti.analysis.domain.metric.MonthPeriod;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link MonthlyDemandSource} 的内存替身（tasks 2.5.2）。
 *
 * <p>按月份配置聚合行；未配置的月份返回空列表（= 该月确无数据），
 * 与真实端口的语义一致（空列表不是「查不到」）。
 *
 * <p>支持按月份注入异常，用于 3.3.15 的「单月失败不回滚其他月份」。
 */
public final class InMemoryMonthlyDemandSource implements MonthlyDemandSource {

    private final Map<String, List<AggregatedDemand>> byMonth = new LinkedHashMap<>();
    private final Map<String, RuntimeException> failures = new LinkedHashMap<>();
    private final List<String> loadedMonths = new ArrayList<>();

    public InMemoryMonthlyDemandSource withMonth(MonthPeriod month, List<AggregatedDemand> rows) {
        byMonth.put(month.text(), List.copyOf(rows));
        return this;
    }

    public InMemoryMonthlyDemandSource failOn(MonthPeriod month) {
        failures.put(month.text(), new IllegalStateException("模拟该月聚合失败：" + month.text()));
        return this;
    }

    /** 按调用顺序记录被取数的月份，供 3.3.17 断言「近 24 个月」窗口。 */
    public List<String> loadedMonths() {
        return List.copyOf(loadedMonths);
    }

    /**
     * 清空配置、故障注入与调用记录。
     *
     * <p>上下文在测试类之间被缓存复用、端口替身是单例：不清理时上一个用例注入的
     * `failOn` 会让下一个用例的「全部成功」断言莫名其妙失败，而失败信息里只有一句
     * 「expected true but was false」，看不出是别的用例留下的故障。
     */
    public InMemoryMonthlyDemandSource clear() {
        byMonth.clear();
        failures.clear();
        loadedMonths.clear();
        return this;
    }

    @Override
    public List<AggregatedDemand> loadMonth(MonthPeriod month) {
        loadedMonths.add(month.text());
        RuntimeException failure = failures.get(month.text());
        if (failure != null) {
            throw failure;
        }
        return new ArrayList<>(byMonth.getOrDefault(month.text(), List.of()));
    }
}
