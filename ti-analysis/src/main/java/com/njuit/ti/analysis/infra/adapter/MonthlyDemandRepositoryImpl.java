package com.njuit.ti.analysis.infra.adapter;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.njuit.ti.analysis.domain.MonthlyDemand;
import com.njuit.ti.analysis.domain.metric.MonthPeriod;
import com.njuit.ti.analysis.domain.repository.MonthlyDemandRepository;
import com.njuit.ti.analysis.infra.mapper.MthDemandMapper;
import com.njuit.ti.analysis.infra.po.MthDemandPO;
import com.njuit.ti.common.enums.HeadcountState;
import com.njuit.ti.common.enums.ValidityState;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.List;

/** mth_demand 仓储实现（tasks 5.1.3）。 */
@Profile("!test")
@Repository
public class MonthlyDemandRepositoryImpl implements MonthlyDemandRepository {

    private final MthDemandMapper mapper;

    public MonthlyDemandRepositoryImpl(MthDemandMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * <b>显式失败，不做半吊子物化。</b>「同月先删后插」要求物理 DELETE，但 V2 规则 3 明写
     * 运行账号一律不持 DELETE 权限，且 mth_demand（V1 A-5）本身没有 is_deleted 列——
     * 逻辑删除也走不通。若改成「只插不删」，重跑会让同月行数翻倍，而看板上表现为
     * 「本月需求莫名涨了一倍」，比报错危险得多。物化方式需 5.x 裁决（tasks.md 已登记）。
     */
    @Override
    public void replaceMonth(MonthPeriod month, List<MonthlyDemand> demands) {
        throw new UnsupportedOperationException(
                "月度需求物化「先删后插」未接入：ti_analysis 无物理 DELETE 权限（V2 规则 3），"
                        + "mth_demand 亦无逻辑删除列（V1 A-5）；需 5.x 裁决后落地");
    }

    @Override
    public List<MonthlyDemand> findByMonth(MonthPeriod month) {
        List<MthDemandPO> rows = mapper.selectList(
                new QueryWrapper<MthDemandPO>().eq("stat_month", month.text()).orderByAsc("id"));
        return rows.stream().map(this::toDomain).toList();
    }

    private MonthlyDemand toDomain(MthDemandPO po) {
        HeadcountState headcountState = "不可计算".equals(po.headcountState)
                ? HeadcountState.NOT_COMPUTABLE : HeadcountState.CALCULATED;
        ValidityState validityState = switch (po.validityState == null ? "" : po.validityState) {
            case "有效期内" -> ValidityState.VALID;
            case "已过期" -> ValidityState.EXPIRED;
            default -> ValidityState.UNDETERMINED;
        };
        return new MonthlyDemand(po.id, po.enterpriseId, po.stdPositionId,
                MonthPeriod.parse(po.statMonth), po.headcount, headcountState,
                po.validPostCount, validityState, po.calcBatchNo, po.computedAt);
    }
}
