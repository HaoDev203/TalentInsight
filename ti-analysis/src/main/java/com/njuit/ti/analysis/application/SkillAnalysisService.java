package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MetricValue;
import com.njuit.ti.analysis.domain.metric.SkillHeatCalculator;
import com.njuit.ti.analysis.domain.port.CooccurrenceReader;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.domain.repository.MetricQueryRepository;

import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * 技能分析服务（tasks 3.4.8；SCN-04、REQ-17、AC-22/AC-58、D-31、BI-11）。
 *
 * <p>三类结果都复用既有口径：热度 → 2.4.12 的 {@link SkillHeatCalculator}；
 * 趋势 → 2.4.x 的 MET-02；关联 → 单技能 Top N。本类不写统计 SQL、不重算公式，
 * 免得看板与分析页对同一指标给出两个答案（BI-11）。
 */
@Service
public final class SkillAnalysisService {

    private final MetricQueryRepository repository;
    private final CooccurrenceReader cooccurrence;
    private final MetricCalculator metricCalculator = new MetricCalculator();
    private final SkillHeatCalculator heatCalculator = new SkillHeatCalculator();

    public SkillAnalysisService(MetricQueryRepository repository, CooccurrenceReader cooccurrence) {
        this.repository = Objects.requireNonNull(repository, "指标取数端口不能为空");
        this.cooccurrence = Objects.requireNonNull(cooccurrence, "共现取数端口不能为空");
    }

    /** 技能热度榜（MET-07）；权重未确认时结果原样带出 `confirmed=false`。 */
    public SkillHeatCalculator.SkillHeatResult heat(MetricFilter filter,
                                                    SkillHeatCalculator.WeightConfig weights) {
        return heatCalculator.calc(repository.loadSkillMetrics(filter), weights);
    }

    /** 技能标签数趋势（MET-02，季度新增口径）。 */
    public MetricValue trend(MetricFilter filter) {
        return metricCalculator.calcSkillTagCount(repository.countSkillTags(filter));
    }

    /**
     * 单技能共现 Top N；支持度由取数侧按「共现帖数 ÷ 该技能帖数」算好后带出。
     * 没有「全技能矩阵」方法——D-31 已把该能力移出本期。
     */
    public List<CooccurrenceReader.Cooccurrence> cooccurrence(long tagId, MetricFilter filter, int topN) {
        if (topN <= 0) {
            throw new IllegalArgumentException("Top N 必须为正：" + topN);
        }
        return cooccurrence.topFor(tagId, filter, topN);
    }
}
