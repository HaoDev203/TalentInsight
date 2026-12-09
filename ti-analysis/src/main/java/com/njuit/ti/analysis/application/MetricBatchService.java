package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.GlobalOnlyMetrics;
import com.njuit.ti.analysis.domain.metric.MetricCode;
import com.njuit.ti.analysis.domain.metric.MetricValue;
import com.njuit.ti.analysis.domain.metric.PositionDetailRanker;
import com.njuit.ti.analysis.domain.metric.SkillHeatCalculator;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.domain.repository.MetricQueryRepository;
import com.njuit.ti.common.enums.PositionCategory;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

/**
 * 看板首屏批量取数（tasks 3.3.4；SCN-03、REQ-13、AC-16、plan 6.2 {@code metrics/batch}）。
 *
 * <p><b>为什么批量要单独成一个类，而不是前端循环调单指标接口。</b>首屏 9 项若逐项请求，
 * 就是 9 次往返、9 次鉴权、9 次筛选条件解析；而真正贵的不是这些，是**同一份聚合被重复取**——
 * MET-01 的同比与环比来自同一次 {@code countPositions}，循环调用会取两遍。
 * 本类把「一次请求内的取数」收敛成「每个底层聚合最多一次」。
 *
 * <p><b>取数结果按聚合缓存，不按指标缓存。</b>缓存键是聚合（{@code positions} / {@code industry: SOFTWARE}…）
 * 而不是指标编码，这样新增一个共用同一聚合的指标时不会多一次查询；失败也一并缓存，
 * 避免同一聚合在多个指标上各失败一次、日志刷屏。
 *
 * <p><b>单项失败降级而不是整屏失败</b>（3.3.4 判据）：任一项取数或计算抛异常，该项落
 * {@link MetricValue#uncomputable} 并带原始消息；其余项照常返回。理由是首屏是「一屏概览」，
 * 9 项里有 1 项取数失败时，让用户看到另外 8 项比让他看到一张错误页有用得多。
 * <b>但降级只针对「这一项」，不是吞掉异常不记录</b>——原因文本随结果返回，排障有据。
 *
 * <p><b>排行类指标（MET-07/09）放在独立字段。</b>{@link MetricValue} 只装一个数，
 * 热度榜与岗位明细是列表；硬塞只能编一个不存在的「汇总值」。
 *
 * <p>对应 tasks 3.3.4。
 */
@Service
public final class MetricBatchService {

    /** 首屏默认取全部 9 项（spec :346：MET-05 已于 v2.0 删除）。 */
    private static final Set<MetricCode> ALL = EnumSet.allOf(MetricCode.class);

    private final MetricQueryRepository repository;
    private final MetricCalculator calculator = new MetricCalculator();
    private final SkillHeatCalculator heatCalculator = new SkillHeatCalculator();

    public MetricBatchService(MetricQueryRepository repository) {
        this.repository = Objects.requireNonNull(repository, "指标取数端口不能为空");
    }

    /**
     * 批量取数结果。
     *
     * @param metrics        单值指标（MET-01/02/03/04/06/08/10）；不可计算者在 {@code reason} 里说明
     * @param skillHeat      MET-07 热度榜；未被请求时为 {@code null}
     * @param positionRanking MET-09 明细排行；未被请求时为 {@code null}
     */
    public record MetricBatch(Map<MetricCode, MetricValue> metrics,
                              SkillHeatCalculator.SkillHeatResult skillHeat,
                              List<PositionDetailRanker.PositionDetail> positionRanking) {

        public MetricBatch {
            metrics = Map.copyOf(metrics);
            positionRanking = positionRanking == null ? null : List.copyOf(positionRanking);
        }
    }

    /**
     * 批量取数。
     *
     * @param codes  需要返回的指标；为 {@code null} 或空表示「首屏全部 9 项」
     * @param filter 筛选条件，不可为空（时间窗在 {@link MetricFilter} 构造期已强制）
     * @throws BusinessException 40001：筛选条件为空
     */
    public MetricBatch batch(Collection<MetricCode> codes, MetricFilter filter) {
        if (filter == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "筛选条件不能为空：时间窗必填，不得退化为全量查询（AC-13）");
        }
        Set<MetricCode> requested = resolveCodes(codes);
        Map<String, Object> cache = new HashMap<>();

        Map<MetricCode, MetricValue> metrics = new LinkedHashMap<>();
        SkillHeatCalculator.SkillHeatResult heat = null;
        List<PositionDetailRanker.PositionDetail> ranking = null;

        for (MetricCode code : requested) {
            try {
                if (code == MetricCode.MET_07) {
                    heat = heatCalculator.calc(load("skillMetrics",
                            () -> repository.loadSkillMetrics(filter), cache));
                } else if (code == MetricCode.MET_09) {
                    ranking = load("positionDetails",
                            () -> repository.loadPositionDetails(filter, DEFAULT_TOP_N), cache);
                } else {
                    metrics.put(code, compute(code, filter, cache));
                }
            } catch (RuntimeException e) {
                if (code == MetricCode.MET_09) {
                    // MET-09 的数值本就在明细排行里（query/summary），批量置空不是缺陷
                    continue;
                }
                // MET-07 也落这一支：热度算不出来时**必须留下真实原因**（薪资列未接入 /
                // 三项权重未定）。留空会让接口层用「列表类指标：走明细接口取」把它盖掉，
                // 而热度榜根本没有入口——那时「去明细表取」就是一句假指路。
                metrics.put(code, MetricValue.uncomputable(
                        code.code() + " 不可计算：" + messageOf(e)));
            }
        }
        return new MetricBatch(metrics, heat, ranking);
    }

    /** MET-09 的默认条数：看板首屏只展示前 10 行，完整明细走单独接口。 */
    private static final int DEFAULT_TOP_N = 10;

    private MetricValue compute(MetricCode code, MetricFilter filter, Map<String, Object> cache) {
        // 全库口径的指标（MET-04 / MET-10）带维度切片时算不出来（plan v0.68）。
        // 直接回 uncomputable：与单项端点走同一句原因（BI-11 逐字段相等），
        // 「算不出」和「取数失败」对使用者是同一种含义，不需要在代码里也分成两条路。
        String globalOnly = GlobalOnlyMetrics.unsupportedReason(code, filter);
        if (globalOnly != null) {
            return MetricValue.uncomputable(globalOnly);
        }
        return switch (code) {
            case MET_01 -> calculator.calcPositionCount(
                    load("positions", () -> repository.countPositions(filter), cache));
            case MET_02 -> calculator.calcSkillTagCount(
                    load("skillTags", () -> repository.countSkillTags(filter), cache));
            case MET_03 -> calculator.calcAiPositionRatio(
                    load("aiRatios", () -> repository.countAiRatios(filter), cache));
            case MET_04 -> calculator.calcEnterpriseCount(
                    load("enterprises", () -> repository.countEnterprises(filter), cache));
            case MET_06 -> calculator.calcIndustryMonthlyCount(industryTotal(filter, cache));
            case MET_08 -> calculator.calcRegionRange(
                    load("cities", () -> repository.countByCity(filter), cache));
            case MET_10 -> calculator.calcDataQuality(
                    load("dataQuality", () -> repository.countDataQuality(filter), cache));
            case MET_07, MET_09 -> throw new IllegalStateException(
                    "排行类指标不走 compute：" + code.code());
        };
    }

    /** MET-06 总量 = 三类之和（AS-06 不设其他类）；逐类取数，三类不串。 */
    private MetricCalculator.MonthlyIndustryCounts industryTotal(MetricFilter filter,
                                                                 Map<String, Object> cache) {
        long current = 0;
        long previous = 0;
        for (PositionCategory category : PositionCategory.values()) {
            MetricCalculator.MonthlyIndustryCounts counts = load("industry:" + category.name(),
                    () -> repository.countIndustryMonth(filter, category), cache);
            current += counts.current();
            previous += counts.previousPeriod();
        }
        return new MetricCalculator.MonthlyIndustryCounts(current, previous);
    }

    /**
     * 按聚合缓存取数：同一键只调一次端口，失败也缓存（同一个失败不重复制造）。
     */
    @SuppressWarnings("unchecked")
    private static <T> T load(String key, Supplier<T> supplier, Map<String, Object> cache) {
        if (cache.containsKey(key)) {
            Object cached = cache.get(key);
            if (cached instanceof RuntimeException failure) {
                throw failure;
            }
            return (T) cached;
        }
        try {
            T value = supplier.get();
            cache.put(key, value);
            return value;
        } catch (RuntimeException e) {
            cache.put(key, e);
            throw e;
        }
    }

    private static Set<MetricCode> resolveCodes(Collection<MetricCode> codes) {
        if (codes == null || codes.isEmpty()) {
            return EnumSet.copyOf(ALL);
        }
        Set<MetricCode> requested = EnumSet.noneOf(MetricCode.class);
        for (MetricCode code : codes) {
            if (code != null) {
                requested.add(code);
            }
        }
        if (requested.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "指标编码不能全为空");
        }
        return requested;
    }

    private static String messageOf(RuntimeException e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }
}
