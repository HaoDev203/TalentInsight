package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.metric.MetricValue;
import com.njuit.ti.analysis.domain.metric.PositionDetailRanker;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.domain.repository.MetricQueryRepository;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * 多维组合查询与汇总（tasks 3.3.6；SCN-03、REQ-10、AC-13、plan 5.4）。
 *
 * <p><b>维度只以 {@link MetricFilter} 表达，本类不拼 SQL。</b>REQ-10 允许五类维度任意组合，
 * 若用「维度名 → 字符串条件」拼 SQL，第一个组合就能拼出注入面，且拼接顺序变了以后同一查询
 * 走不到索引——这也是 3.3.6 判据明写「禁止字符串拼 SQL」的原因。真正的 WHERE 由端口实现
 * （MyBatis 映射）按对象展开，服务层只负责组装与校验。
 *
 * <p><b>「区域」是一个维度、两级取值。</b>省与市同属区域维度（REQ-11 两级下钻），
 * 界面上「筛选维度」只勾一次；把它们算成两个维度会让「省 + 市」在统计口径里变成二维交叉，
 * 而实际是「江苏省内南京市」的单点。
 *
 * <p><b>本类不算指标口径。</b>需求量与排行分别交 {@link MetricCalculator} 与
 * {@link PositionDetailRanker}（BI-11）。
 *
 * <p><b>索引可用性不在本类验证</b>：{@code type != ALL} 需要真实执行计划，属 5.8 集成回归；
 * 本类只保证筛选条件完整下传，否则 5.8 拿到的是一个已被丢维度的查询，索引断言会假绿。
 *
 * <p>对应 tasks 3.3.6。
 */
@Service
public final class DimensionQueryService {

    private final MetricQueryRepository repository;
    private final MetricCalculator calculator = new MetricCalculator();

    public DimensionQueryService(MetricQueryRepository repository) {
        this.repository = Objects.requireNonNull(repository, "指标取数端口不能为空");
    }

    /**
     * 汇总结果。
     *
     * @param positionCount   符合条件的去重岗位数（MET-01 口径）
     * @param ranking         按需求量降序的明细
     * @param activeDimensions 本次实际生效的维度名称（时间/区域/企业/岗位/技能），供界面回显「当前筛选」
     */
    public record DimensionSummary(MetricValue positionCount,
                                   List<PositionDetailRanker.PositionDetail> ranking,
                                   List<String> activeDimensions) {

        public DimensionSummary {
            ranking = List.copyOf(ranking);
            activeDimensions = List.copyOf(activeDimensions);
        }
    }

    /**
     * 按五维组合汇总。
     *
     * @param filter 组合条件（不可为空；时间窗在构造期已强制）
     * @param topN   明细条数，必须为正
     */
    public DimensionSummary summarize(MetricFilter filter, int topN) {
        if (filter == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "筛选条件不能为空：时间窗必填，不得退化为全量查询（AC-13）");
        }
        if (topN <= 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "排行条数必须为正：" + topN);
        }

        MetricValue count = calculator.calcPositionCount(repository.countPositions(filter));
        List<PositionDetailRanker.PositionDetail> ranking =
                repository.loadPositionDetails(filter, topN);
        return new DimensionSummary(count, ranking, dimensionsOf(filter));
    }

    /** 按条件对象反推「哪些维度真的设了值」，不猜、不按界面开关。 */
    private static List<String> dimensionsOf(MetricFilter filter) {
        List<String> dimensions = new ArrayList<>(5);
        dimensions.add("时间");
        if (filter.province() != null || filter.city() != null) {
            dimensions.add("区域");
        }
        if (filter.enterpriseId() != null) {
            dimensions.add("企业");
        }
        if (filter.stdPositionId() != null) {
            dimensions.add("岗位");
        }
        if (filter.skillTagId() != null) {
            dimensions.add("技能");
        }
        return dimensions;
    }
}
