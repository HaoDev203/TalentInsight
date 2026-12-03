package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.metric.TimeGranularity;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.domain.repository.MetricQueryRepository;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * 趋势折线序列（tasks 3.3.12；SCN-03、REQ-13、AC-16/17/56）。
 *
 * <p><b>粒度决定点数，不决定聚合方式。</b>spec MET-01 原文「折线时间粒度：选季度则按天、选年度则按月」——
 * 选季度时一个点是一天，选年度时一个点是一个月。月份展开交给 {@link MonthPeriod#expandBy}
 * （2.1.9 的唯一实现点），本类不重复拼日期。
 *
 * <p><b>「无数据」与「0 值」必须分开</b>（3.3.12 判据）：
 * <ul>
 *   <li>整个筛选范围一条都没有 → {@code points} 为<b>空数组</b> + 文案「无符合条件数据」（AC-17）。
 *       返回一串 0 会画出一条贴底的折线，用户以为「这段时间没人招人」，而实际是「没采到」；</li>
 *   <li>范围里有数据、某个月恰好为 0 → 照常出点，值是 0。这是真实的 0，不是缺失。</li>
 * </ul>
 * 判据是<b>整段范围的总量</b>：总量为 0 才判定「无匹配」。按点判会把「某月无人招聘」误判成无数据。
 *
 * <p><b>三处同值（AC-56）。</b>序列的每个点都来自同一个端口、同一个筛选口径，
 * 求和必然等于汇总值；本类不做任何「补齐」「平滑」，否则看板与导出会对不上。
 *
 * <p>对应 tasks 3.3.12。
 */
@Service
public final class TrendSeriesService {

    /** AC-17 的提示文案（界面直接展示，不另做映射）。 */
    static final String NO_DATA_MESSAGE = "无符合条件数据";

    private final MetricQueryRepository repository;

    public TrendSeriesService(MetricQueryRepository repository) {
        this.repository = Objects.requireNonNull(repository, "指标取数端口不能为空");
    }

    /**
     * 一个折线点。
     *
     * @param label 横轴标签：季度粒度 {@code YYYY-MM-DD}，年度粒度 {@code YYYY-MM}
     * @param value 值；本类只会给出非空值——无数据时整段返回空数组，而不是逐点 null
     */
    public record TrendPoint(String label, Double value) {
    }

    /**
     * 折线序列。
     *
     * @param granularity 粒度
     * @param points      点集；无匹配数据时为空
     * @param message     无匹配时的提示文案；有数据时为 {@code null}
     */
    public record TrendSeries(TimeGranularity granularity, List<TrendPoint> points, String message) {

        public TrendSeries {
            points = List.copyOf(points);
        }
    }

    /**
     * 生成趋势序列。
     *
     * @param filter      筛选条件（时间窗必填）
     * @param anchor      粒度锚点：季度取该月所在季度，年度取该年
     * @param granularity 粒度
     * @throws BusinessException 40001：任一入参为空
     */
    public TrendSeries series(MetricFilter filter, MonthPeriod anchor, TimeGranularity granularity) {
        if (filter == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "筛选条件不能为空：时间窗必填（AC-13）");
        }
        if (anchor == null || granularity == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "锚点月份与粒度都不能为空");
        }

        List<TrendPoint> points = granularity == TimeGranularity.YEAR
                ? monthlyPoints(filter, anchor)
                : dailyPoints(filter, anchor);

        double total = 0;
        for (TrendPoint point : points) {
            total += point.value();
        }
        if (total == 0) {
            return new TrendSeries(granularity, List.of(), NO_DATA_MESSAGE);
        }
        return new TrendSeries(granularity, points, null);
    }

    private List<TrendPoint> monthlyPoints(MetricFilter filter, MonthPeriod anchor) {
        List<MonthPeriod> months = anchor.expandBy(TimeGranularity.YEAR);
        List<TrendPoint> points = new ArrayList<>(months.size());
        for (MonthPeriod month : months) {
            MetricCalculator.PositionCounts counts =
                    repository.countPositions(inMonth(filter, month));
            points.add(new TrendPoint(month.text(), (double) counts.current()));
        }
        return points;
    }

    private List<TrendPoint> dailyPoints(MetricFilter filter, MonthPeriod anchor) {
        List<MonthPeriod> months = anchor.expandBy(TimeGranularity.QUARTER);
        List<TrendPoint> points = new ArrayList<>(months.size() * 31);
        for (MonthPeriod month : months) {
            List<LocalDate> days = month.days();
            MetricFilter monthFilter = inMonth(filter, month);
            for (LocalDate day : days) {
                points.add(new TrendPoint(day.toString(),
                        (double) repository.countPositionsOnDay(monthFilter, day)));
            }
        }
        return points;
    }

    /** 把筛选条件收窄到单月，其余维度原样保留（丢维度会让折线与汇总对不上）。 */
    private static MetricFilter inMonth(MetricFilter filter, MonthPeriod month) {
        return new MetricFilter(month, month, filter.province(), filter.city(),
                filter.enterpriseId(), filter.stdPositionId(), filter.skillTagId());
    }
}
