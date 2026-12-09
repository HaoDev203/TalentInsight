package com.njuit.ti.analysis.domain.metric;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 岗位需求明细排序器（tasks 2.4.12 · REQ-45 · AC-52 · spec MET-09 · D-23）。
 *
 * <p><b>明细只有四列</b>：岗位名称、需求量、同比、核心技能要求。**不含紧缺指数与紧缺状态**——
 * D-23 明文「岗位需求明细的紧缺指数与紧缺状态本期不做；MET-09 只保留岗位名称、需求量、同比、
 * 核心技能要求」。旧口径（供需比、薪资溢价、招聘周期三项合成 0–100 分并给「紧缺／关注／平稳」
 * 状态）已随 v1.2 移出范围，故本类<b>不预留</b>任何 {@code shortage*} 字段：类型上不存在，
 * 就不会有人「先填个 0 占位」。</p>
 *
 * <p><b>本类不判定「核心技能」</b>：哪些技能算核心由抽取与标签映射决定（T-01/T-02），
 * 入参直接给 {@code coreSkills}。若在这里按频次或权重再筛一遍，同一条口径就会有两处实现（BI-11）。</p>
 *
 * <p><b>同比口径与 MET-01 一致</b>：(本期 − 同期)/同期×100（spec MET-09「同比 = 该岗位需求量的
 * 同比增速」）。同期为 0 时 {@code yoy=null} + 原因——不是 0%，也不是无穷（BI-12）。</p>
 *
 * <p><b>排序确定性</b>：需求量降序，同量按岗位名升序。不指定次序时 JVM 的稳定排序会保留入参顺序，
 * 而 SQL 未加 {@code ORDER BY} 时行序不稳定，同一个看板两次打开可能出现不同排列。</p>
 */
public final class PositionDetailRanker {

    /**
     * 明细行的输入：需求量与去年同期的数，同比由本类计算。
     *
     * @param name               岗位名称（标准岗位名，已归一——未归一者不得参与排行，BI-04）
     * @param current            本期需求量
     * @param samePeriodLastYear 去年同期需求量（同比基数）
     * @param coreSkills         核心技能要求，由抽取与标签映射给出
     */
    public record PositionRankInput(String name, long current, long samePeriodLastYear,
                                    List<String> coreSkills) {

        public PositionRankInput {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("岗位名称不能为空");
            }
            if (current < 0) {
                throw new IllegalArgumentException("本期需求量不能为负: " + current);
            }
            if (samePeriodLastYear < 0) {
                throw new IllegalArgumentException("同期需求量不能为负: " + samePeriodLastYear);
            }
            coreSkills = coreSkills == null ? List.of() : List.copyOf(coreSkills);
        }
    }

    /**
     * 明细行（MET-09 的四列 + 同比不可计算原因）。
     *
     * <p>{@code yoyReason} 不是第五个展示列，而是 {@code yoy} 为 {@code null} 时的解释：
     * 构造期强制「{@code yoy == null} 必须给理由」，否则调用方无法区分「不可计算」与「忘了填」。</p>
     *
     * <p><b>v3.17 起界面展示「覆盖城市」而非「同比」</b>：系统只有一期数据，同期分母恒为 0，
     * 每一行都只能是「不可计算」。故 {@code cities} 上界面、{@code yoy} / {@code yoyReason}
     * 仍随响应返回但不再展示——**口径没废**，将来有跨年数据可原样换回两列。</p>
     *
     * @param positionName 岗位名称
     * @param demandCount  需求量
     * @param yoy          同比增速（%）；同期为 0 时为 {@code null}
     * @param yoyReason    同比不可计算的原因；{@code yoy} 非空时可为 {@code null}
     * @param coreSkills   核心技能要求
     * @param cities       覆盖城市（按该岗位内帖数降序）；无城市数据时为空列表，界面显示「—」
     */
    public record PositionDetail(String positionName, long demandCount, Double yoy,
                                 String yoyReason, List<String> coreSkills,
                                 List<String> cities) {

        public PositionDetail {
            if (positionName == null || positionName.isBlank()) {
                throw new IllegalArgumentException("岗位名称不能为空");
            }
            if (yoy == null && (yoyReason == null || yoyReason.isBlank())) {
                throw new IllegalArgumentException(
                        "同比为 null 时必须给出原因：不可计算要显式，禁止以 0% 代填（BI-12）");
            }
            coreSkills = coreSkills == null ? List.of() : List.copyOf(coreSkills);
            cities = cities == null ? List.of() : List.copyOf(cities);
        }
    }

    /**
     * 生成按需求量降序的明细（不带城市）。
     *
     * @param inputs 已归一的岗位需求聚合行；空列表返回空明细
     */
    public List<PositionDetail> rank(List<PositionRankInput> inputs) {
        return rank(inputs, Map.of());
    }

    /**
     * 生成按需求量降序的明细，并把覆盖城市挂到每行。
     *
     * <p>{@code citiesByPosition} 用重载而不是并进 {@link PositionRankInput}：城市是**展示属性**，
     * 不参与同比与排序的计算，塞进输入侧会让「聚合输入」与「展示附加信息」混成一层，
     * 也会让只关心排序的既有调用方被迫多传一个参数。</p>
     *
     * @param inputs           已归一的岗位需求聚合行；空列表返回空明细
     * @param citiesByPosition 岗位名 → 覆盖城市（已按帖数降序）；缺项时该行为空列表
     */
    public List<PositionDetail> rank(List<PositionRankInput> inputs,
                                     Map<String, List<String>> citiesByPosition) {
        if (inputs == null) {
            throw new IllegalArgumentException("岗位聚合列表不能为空");
        }
        Map<String, List<String>> cities = citiesByPosition == null ? Map.of() : citiesByPosition;
        List<PositionDetail> details = new ArrayList<>(inputs.size());
        for (PositionRankInput input : inputs) {
            if (input == null) {
                throw new IllegalArgumentException("岗位聚合行中不能有 null 元素");
            }
            Double yoy = null;
            String reason = null;
            if (input.samePeriodLastYear() == 0) {
                reason = "基数为0";
            } else {
                yoy = Math.round((input.current() - input.samePeriodLastYear()) * 10000.0
                        / input.samePeriodLastYear()) / 100.0;
            }
            details.add(new PositionDetail(input.name(), input.current(), yoy, reason,
                    input.coreSkills(), cities.getOrDefault(input.name(), List.of())));
        }
        details.sort(Comparator.comparingLong(PositionDetail::demandCount).reversed()
                .thenComparing(PositionDetail::positionName));
        return details;
    }
}
