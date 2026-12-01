package com.njuit.ti.resource.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 资源覆盖率计算（spec REQ-24 / AC-61 / D-32 / DC-10）。
 *
 * <p>**分母口径只在本类实现一次**（BI-11）：{@code CoverageService}（3.6.8）只取数不重算，
 * 3.6.7 的用例直接对拍本类结果。
 *
 * <p>四条口径：
 * <ol>
 *   <li>分母 = 全部已维护知识技能点，**未关联课程技能标签者不计入**（DC-10、AC-59）——
 *       判定复用 {@link KnowledgePoint#coverageEligible()}，不在本类重新解释「已关联」；</li>
 *   <li>分子 = 已关联**至少 1 个可下载案例**的知识技能点（D-32）；可下载复用
 *       {@link ProjectCase#countable()}（路径非空且字节数 &gt; 0）；</li>
 *   <li>覆盖关系按 {@link CaseKnowledgePoint#knowledgePointId()} 匹配，不按名称——
 *       名称可改，标识不可改；案例挂在入参列表之外的知识点上时不影响本范围的分子分母
 *       （跨课程复用 D-30 的正常情形）；</li>
 *   <li>分母为 0 → {@code rate=null} + 「基数为0」，不返回 0（BI-12：0 会被读成「一个都没覆盖」，
 *       与「没有可统计的对象」是两回事）。</li>
 * </ol>
 *
 * <p>对应 tasks 2.4.13 / 2.4.14。
 */
public final class CoverageCalculator {

    /** 与 {@code MetricCalculator} 的「基数为0」同一文案：分母为空时不伪装成 0%。 */
    private static final String REASON_ZERO_BASE = "基数为0";

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /**
     * @param knowledgePoints 范围内全部已维护知识技能点（含未关联标签者，由本类剔除）
     * @param projectCases    范围内全部项目案例（含不可下载者，由本类剔除）
     */
    public CoverageReport calculate(List<KnowledgePoint> knowledgePoints, List<ProjectCase> projectCases) {
        Map<Long, KnowledgePoint> eligible = eligiblePoints(knowledgePoints);
        Set<Long> coveredIds = coveredPointIds(projectCases);

        List<CoverageReport.UncoveredPoint> uncovered = new ArrayList<>();
        int covered = 0;
        for (KnowledgePoint point : eligible.values()) {
            if (coveredIds.contains(point.id())) {
                covered++;
            } else {
                uncovered.add(new CoverageReport.UncoveredPoint(point.code(), point.name()));
            }
        }

        int total = eligible.size();
        if (total == 0) {
            return new CoverageReport(0, 0, null, REASON_ZERO_BASE, List.of());
        }
        BigDecimal rate = BigDecimal.valueOf(covered)
                .multiply(HUNDRED)
                .divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP);
        return new CoverageReport(covered, total, rate.doubleValue(), null, uncovered);
    }

    /** 分母成员：已关联课程标签的技能点，按标识去重（同一技能点重复传入只计一次）。 */
    private static Map<Long, KnowledgePoint> eligiblePoints(List<KnowledgePoint> knowledgePoints) {
        if (knowledgePoints == null) {
            throw new IllegalArgumentException("知识技能点列表不能为空");
        }
        Map<Long, KnowledgePoint> eligible = new LinkedHashMap<>();
        for (KnowledgePoint point : knowledgePoints) {
            if (point == null) {
                throw new IllegalArgumentException("知识技能点列表不能含空元素");
            }
            if (point.id() == null) {
                throw new IllegalArgumentException(
                        "知识技能点缺少标识，无法参与覆盖率统计：" + point.code());
            }
            if (point.coverageEligible()) {
                eligible.putIfAbsent(point.id(), point);
            }
        }
        return eligible;
    }

    /** 分子来源：可下载案例所关联的知识点标识（不可下载的案例整体不参与）。 */
    private static Set<Long> coveredPointIds(List<ProjectCase> projectCases) {
        if (projectCases == null) {
            throw new IllegalArgumentException("项目案例列表不能为空");
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (ProjectCase projectCase : projectCases) {
            if (projectCase == null) {
                throw new IllegalArgumentException("项目案例列表不能含空元素");
            }
            if (!projectCase.countable()) {
                continue;
            }
            for (CaseKnowledgePoint link : projectCase.knowledgePointLinks()) {
                ids.add(link.knowledgePointId());
            }
        }
        return ids;
    }

    /**
     * 覆盖率结果（对应 plan 6.2 {@code /resource/coverage} 的 {@code covered / total / rate / reason}，
     * 外加 AC-61 要求的未覆盖清单）。
     *
     * @param rate   百分比，保留一位小数；分母为 0 时为 {@code null}
     * @param reason 不可计算原因；可计算时为空
     */
    public record CoverageReport(int covered, int total, Double rate, String reason,
                                 List<UncoveredPoint> uncovered) {

        public CoverageReport {
            if (covered < 0 || total < 0) {
                throw new IllegalArgumentException("覆盖率计数不能为负");
            }
            if (covered > total) {
                throw new IllegalArgumentException(
                        "已覆盖数 " + covered + " 不能超过分母总数 " + total);
            }
            if (total == 0 ? rate != null : rate == null) {
                throw new IllegalArgumentException(
                        "rate 仅在分母为 0 时为空，其余情况必须有值");
            }
            uncovered = uncovered == null ? List.of() : List.copyOf(uncovered);
        }

        /** 是否可计算（BI-12：不可计算时前端显示原因而非 0）。 */
        public boolean computable() {
            return rate != null;
        }

        /** 未覆盖的知识技能点（AC-61 要求可列出）。 */
        public record UncoveredPoint(String kpCode, String kpName) {

            public UncoveredPoint {
                if (kpCode == null || kpCode.isBlank()) {
                    throw new IllegalArgumentException("未覆盖技能点的编码不能为空");
                }
            }
        }
    }
}
