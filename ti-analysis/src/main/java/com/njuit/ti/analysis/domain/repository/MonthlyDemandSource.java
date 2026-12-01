package com.njuit.ti.analysis.domain.repository;

import com.njuit.ti.analysis.domain.metric.MonthPeriod;

import java.util.List;

/**
 * 月度需求的取数端口（**只读**，读 {@code v_post_for_analysis}；plan 4.1 规则 2、spec B.5）。
 *
 * <p><b>为什么单独一个端口，而不是给 {@link MetricQueryRepository} 加方法：</b>
 * 指标端口的口径是「按指标取数」，物化任务的口径是「按企业×岗位聚合」——两者入参相同、
 * 输出形态完全不同。混在一个接口里，指标实现类会被迫实现与它无关的聚合方法（空实现或抛异常），
 * 而空实现一旦被调用就是静默的空结果。
 *
 * <p><b>聚合在 SQL 侧完成</b>（{@code GROUP BY enterprise_id, std_position_id}），
 * 本端口不返回帖子明细：把二十万条帖子拉进内存再分组，是 NFR-07 的 3 秒看板撑不住的写法。
 *
 * <p>对应 tasks 3.3.15 / 3.3.16。
 */
public interface MonthlyDemandSource {

    /**
     * 聚合行：某企业某标准岗位在某月的人数与有效帖数（spec B.5）。
     *
     * @param enterpriseId  企业；不可为空
     * @param stdPositionId 标准岗位；<b>可为空</b>——未归一的职位不该生成记录（BI-04），
     *                      端口原样带出由服务端过滤，而不是在 SQL 里静默丢弃（丢弃后无法解释「为什么少了」）
     * @param headcount     招聘人数之和；{@code null} = 该组全部帖都没标人数，
     *                      <b>不是 0</b>（DC-07：缺失不得记 0）
     * @param postCount     有效发布帖数，必须 ≥ 1
     */
    record AggregatedDemand(Long enterpriseId, Long stdPositionId,
                            Integer headcount, int postCount) {

        public AggregatedDemand {
            if (enterpriseId == null) {
                throw new IllegalArgumentException("聚合行的企业不能为空");
            }
            if (postCount < 1) {
                throw new IllegalArgumentException("有效发布帖数必须 ≥ 1（ck_mth_24）：" + postCount);
            }
            if (headcount != null && headcount < 1) {
                throw new IllegalArgumentException(
                        "人数有值时必须 ≥ 1；缺失请传 null（ck_mth_22）：" + headcount);
            }
        }
    }

    /**
     * 取某月的聚合行。
     *
     * <p>调用方：tasks 3.3.16 `MonthlyDemandRebuildService`。
     *
     * @param month 统计月份
     * @return 该月全部聚合行；空列表表示该月确无数据（不是「查不到」）
     */
    List<AggregatedDemand> loadMonth(MonthPeriod month);
}
