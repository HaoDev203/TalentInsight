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

import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * 单指标查询服务（tasks 3.3.2；SCN-03、REQ-10、AC-13、plan 5.4）。
 *
 * <p><b>本类只有转发与装配，没有任何算法。</b>口径一律在 {@link MetricCalculator}（2.4.6~2.4.12，
 * BI-11「口径唯一」）：若这里再写一遍「(本期−同期)/同期」，看板与报表就会各有一个实现，
 * 而两个数字不一致时无法判断哪边是对的。
 *
 * <p><b>时间窗不设默认值。</b>{@link MetricFilter} 在构造期就拒绝空时间窗（40001），
 * 本类不提供「不传就查全年」的重载——默认全年会让一次误传静默变成一次全表聚合，
 * 界面上看不出「其实没筛」。
 *
 * <p><b>排行类指标不进 {@link #query}。</b>MET-07 是带名次的热度列表、MET-09 是明细排行，
 * {@link MetricValue} 只承载一个可展示数值。硬塞只能编一个「汇总值」（如 Top1 分数），
 * 那是新口径而不是已有口径，故显式拒绝并给专用入口 {@link #skillHeat} / {@link #positionRanking}。
 *
 * <p><b>MET-06 的总量由三类相加</b>：AS-06 明确三分类「不设其他类」，故总量 = 三类之和；
 * 相加这一步不改变任何单类口径，逐类仍走 {@link MetricCalculator#calcIndustryCategoryRatio}。
 *
 * <p>对应 tasks 3.3.2。
 */
@Service
public final class MetricQueryService {

    private final MetricQueryRepository repository;
    private final MetricCalculator calculator = new MetricCalculator();
    private final SkillHeatCalculator heatCalculator = new SkillHeatCalculator();
    private final PositionDetailRanker ranker = new PositionDetailRanker();

    public MetricQueryService(MetricQueryRepository repository) {
        this.repository = Objects.requireNonNull(repository, "指标取数端口不能为空");
    }

    /**
     * 查询单指标。
     *
     * @param code   指标编码；MET-07 / MET-09 请改用 {@link #skillHeat} / {@link #positionRanking}
     * @param filter 筛选条件，不可为空（时间窗在构造期已强制）
     * @throws BusinessException 40001：筛选条件为空，或指标为排行类
     */
    public MetricValue query(MetricCode code, MetricFilter filter) {
        if (code == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "指标编码不能为空");
        }
        if (filter == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "筛选条件不能为空：时间窗必填，不得退化为全量查询（AC-13）");
        }
        // 全库口径的指标带维度切片时算不出来（plan v0.68）。这里回 value=null + reason，
        // 而不是抛 40001：批量端点在同样的条件下也是 value=null + reason（BI-11 两个入口逐字段相等），
        // 一个抛错一个给值会让「这个指标到底能不能算」取决于调了哪个端点。
        String globalOnly = GlobalOnlyMetrics.unsupportedReason(code, filter);
        if (globalOnly != null) {
            return MetricValue.uncomputable(globalOnly);
        }
        try {
            return switch (code) {
                case MET_01 -> calculator.calcPositionCount(repository.countPositions(filter));
                case MET_02 -> calculator.calcSkillTagCount(repository.countSkillTags(filter));
                case MET_03 -> calculator.calcAiPositionRatio(repository.countAiRatios(filter));
                case MET_04 -> calculator.calcEnterpriseCount(repository.countEnterprises(filter));
                case MET_06 -> calculator.calcIndustryMonthlyCount(industryTotal(filter));
                case MET_07, MET_09 -> throw new BusinessException(ErrorCode.PARAM_INVALID,
                        code.code() + " 是排行类指标，请使用热度/明细接口（无单一汇总值）");
                case MET_08 -> calculator.calcRegionRange(repository.countByCity(filter));
                case MET_10 -> calculator.calcDataQuality(repository.countDataQuality(filter));
            };
        } catch (BusinessException e) {
            // 「调用方式不对」（排行类指标）仍走 40001：降级成 value=null 会让界面显示
            // 「无法计算」，而真相是调错了端点，见 MetricValue#uncomputable(MetricCode, RuntimeException)。
            throw e;
        } catch (RuntimeException e) {
            // **与批量端点同一句原因**（BI-11）。仓储对「缺口径」的指标（MET-06 产业趋势）
            // 显式抛 UnsupportedOperationException；批量端点把它降级为 value=null + reason，
            // 单项端点此前没有这层 catch，同一个指标于是拿到「500 系统错误」而批量拿到
            // 「不可计算：…」（MET-06 实测复现，2026-12-10）。拼前缀只在 MetricValue 里做一次。
            return MetricValue.uncomputable(code, e);
        }
    }

    /**
     * MET-07 技能热度排行。
     *
     * @param filter 筛选条件
     * @return 带名次与三项构成的列表；权重为建议值（{@code confirmed=false}）
     */
    public SkillHeatCalculator.SkillHeatResult skillHeat(MetricFilter filter) {
        requireFilter(filter);
        return heatCalculator.calc(repository.loadSkillMetrics(filter));
    }

    /**
     * MET-09 岗位需求明细排行。
     *
     * @param filter 筛选条件
     * @param topN   取前 N 条，必须为正
     */
    public List<PositionDetailRanker.PositionDetail> positionRanking(MetricFilter filter, int topN) {
        requireFilter(filter);
        if (topN <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "排行条数必须为正：" + topN);
        }
        return repository.loadPositionDetails(filter, topN);
    }

    /**
     * MET-06 的当月总量与上月总量：三类产业逐类取数后相加（不含「其他」，spec v3.19）。
     *
     * <p>逐类取数而不是一次 `GROUP BY`：三类互不串是 2.4.9 的判据，混在一个结果里就得靠调用方再拆。
     */
    private MetricCalculator.MonthlyIndustryCounts industryTotal(MetricFilter filter) {
        long current = 0;
        long previous = 0;
        for (PositionCategory category : PositionCategory.industryValues()) {
            MetricCalculator.MonthlyIndustryCounts counts =
                    repository.countIndustryMonth(filter, category);
            current += counts.current();
            previous += counts.previousPeriod();
        }
        return new MetricCalculator.MonthlyIndustryCounts(current, previous);
    }

    private static void requireFilter(MetricFilter filter) {
        if (filter == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "筛选条件不能为空：时间窗必填（AC-13）");
        }
    }
}
