package com.njuit.ti.analysis.interfaces.dto;

import java.util.List;

/**
 * 多维组合汇总视图（`GET /query/summary`；plan 6.2；tasks 4.4.4）。
 *
 * <p>{@code activeDimensions} 原样回显「本次哪些维度真的生效了」——前端据此勾选筛选器，
 * 而不是按自己发出去的参数回显：参数可能被服务端归一（空串→不限、市名不命中省→按市），
 * 界面按自己的记忆显示就会与结果不符。
 *
 * @param positionCount  符合条件的去重岗位数（MET-01 口径，含不可计算原因）
 * @param ranking        按需求量降序的明细（条数由 `topN` 决定）
 * @param activeDimensions 实际生效的维度名（时间/区域/企业/岗位/技能）
 */
public record DimensionSummaryVO(MetricVO positionCount,
                                 List<PositionVO> ranking,
                                 List<String> activeDimensions) {

    public DimensionSummaryVO {
        ranking = List.copyOf(ranking);
        activeDimensions = List.copyOf(activeDimensions);
    }

    /**
     * 明细行：MET-09 的展示四列 + 同比（口径保留，当前不展示）。
     *
     * <p><b>v3.17 起界面用 {@code cities} 替代 {@code yoy} / {@code yoyReason}</b>：
     * 系统只有一期数据，同期分母恒为 0，同比每一行都只能是「不可计算」。两字段仍返回，
     * 有跨年数据时可原样换回——**别因为界面上没有就删掉它们**。
     *
     * @param yoy      同比增速（%）；同期为 0 时为 {@code null}
     * @param yoyReason 同比不可计算的原因；{@code yoy} 非空时可为 {@code null}
     * @param cities   覆盖城市（按该岗位内帖数降序，**全量返回**；界面只展示前 3 个并写「等 N 城」）
     */
    public record PositionVO(String positionName, long demandCount, Double yoy,
                             String yoyReason, List<String> coreSkills, List<String> cities) {

        public PositionVO {
            coreSkills = List.copyOf(coreSkills);
            cities = cities == null ? List.of() : List.copyOf(cities);
        }
    }
}
