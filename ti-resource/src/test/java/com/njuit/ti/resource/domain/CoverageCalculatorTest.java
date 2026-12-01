package com.njuit.ti.resource.domain;

import com.njuit.ti.common.enums.ProjectResourceType;
import com.njuit.ti.common.enums.TagType;
import com.njuit.ti.resource.domain.CoverageCalculator.CoverageReport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * tasks 2.4.13：资源覆盖率（spec AC-61、D-32、DC-10）。
 *
 * <p>口径唯一写在这里，下游 {@code CoverageService}（3.6.8）只取数不重算：
 * <ul>
 *   <li>分子 = 已关联**至少 1 个可下载案例**的知识技能点（D-32）；</li>
 *   <li>分母 = 全部已维护知识技能点，**未关联课程技能标签者不计入**（DC-10、AC-59）；</li>
 *   <li>可下载 = {@code storagePath} 非空**且** {@code sizeBytes > 0}（沿用 2.2.17 已落地的判定）；</li>
 *   <li>分母为 0 → {@code rate=null} +「基数为0」，不返回 0（BI-12）。</li>
 * </ul>
 *
 * <p>覆盖关系走 {@link CaseKnowledgePoint} 关联实体的 {@code knowledgePointId}，
 * 不按名称匹配——名称可改，标识不可改（D-30 的反查方向）。
 */
@DisplayName("2.4.13 资源覆盖率（AC-61 · D-32 · DC-10）")
class CoverageCalculatorTest {

    private static final LocalDateTime UPLOADED_AT = LocalDateTime.of(2026, 11, 30, 8, 0);
    private static final CoverageCalculator CALCULATOR = new CoverageCalculator();

    @Nested
    @DisplayName("分子与分母口径")
    class NumeratorAndDenominator {

        @Test
        @DisplayName("120 个技能点、118 个已覆盖 → 98.3 且未覆盖 2 个（AC-61）")
        void oneHundredEighteenOfOneHundredTwenty() {
            List<KnowledgePoint> points = points(120);
            List<ProjectCase> cases = casesCovering(1, 118);

            CoverageReport report = CALCULATOR.calculate(points, cases);

            assertThat(report.total()).isEqualTo(120);
            assertThat(report.covered()).isEqualTo(118);
            assertThat(report.rate()).isEqualTo(98.3);
            assertThat(report.uncovered()).hasSize(2);
            assertThat(report.uncovered())
                    .extracting(CoverageReport.UncoveredPoint::kpCode)
                    .containsExactlyInAnyOrder(codeOf(119), codeOf(120));
        }

        @Test
        @DisplayName("未关联课程标签的技能点不进分母（DC-10、AC-59）")
        void untaggedPointsLeaveDenominator() {
            List<KnowledgePoint> points = new ArrayList<>(points(120));
            // 111~120 未关联标签 → 分母应为 110
            for (int i = 110; i < 120; i++) {
                points.set(i, kp(i + 1, false));
            }

            CoverageReport report = CALCULATOR.calculate(points, casesCovering(1, 108));

            assertThat(report.total()).isEqualTo(110);
            assertThat(report.covered()).isEqualTo(108);
            assertThat(report.rate()).isEqualTo(98.2);
        }

        @Test
        @DisplayName("未关联标签者即使有可下载案例，也不进分子分母")
        void untaggedPointWithCaseCountsNowhere() {
            List<KnowledgePoint> points = List.of(kp(1, true), kp(2, false));
            List<ProjectCase> cases = casesCovering(1, 1);

            CoverageReport report = CALCULATOR.calculate(points, cases);

            assertThat(report.total()).isEqualTo(1);
            assertThat(report.covered()).isEqualTo(1);
            assertThat(report.rate()).isEqualTo(100.0);
            assertThat(report.uncovered()).isEmpty();
        }

        @Test
        @DisplayName("同一技能点被多个案例覆盖只计一次")
        void multipleCasesForSamePointCountOnce() {
            List<KnowledgePoint> points = List.of(kp(1, true), kp(2, true));
            List<ProjectCase> cases = List.of(
                    projectCase(1L, 1L, "cases/a.zip", 1024L),
                    projectCase(2L, 1L, "cases/b.zip", 2048L));

            CoverageReport report = CALCULATOR.calculate(points, cases);

            assertThat(report.covered()).isEqualTo(1);
            assertThat(report.total()).isEqualTo(2);
            assertThat(report.rate()).isEqualTo(50.0);
        }

        @Test
        @DisplayName("一个案例覆盖跨课程多个技能点 → 全部计入分子（D-30）")
        void oneCaseMayCoverSeveralPoints() {
            List<KnowledgePoint> points = List.of(kp(1, true), kp(2, true), kp(3, true));
            ProjectCase shared = new ProjectCase(1L, "跨课程案例", ProjectResourceType.CODE_PROJECT,
                    "shared.zip", "cases/shared.zip", "application/zip", 4096L,
                    "电商订单履约", 9L, UPLOADED_AT,
                    List.of(new CaseKnowledgePoint(null, 1L, 1L),
                            new CaseKnowledgePoint(null, 2L, 1L),
                            new CaseKnowledgePoint(null, 3L, 2L)));

            CoverageReport report = CALCULATOR.calculate(points, List.of(shared));

            assertThat(report.covered()).isEqualTo(2);
            assertThat(report.rate()).isEqualTo(66.7);
            assertThat(report.uncovered())
                    .extracting(CoverageReport.UncoveredPoint::kpCode)
                    .containsExactly(codeOf(3));
        }

        @Test
        @DisplayName("全覆盖 → 100.0")
        void fullCoverage() {
            CoverageReport report = CALCULATOR.calculate(points(3), casesCovering(1, 3));

            assertThat(report.rate()).isEqualTo(100.0);
            assertThat(report.uncovered()).isEmpty();
        }
    }

    @Nested
    @DisplayName("可下载是计数前置条件（D-32）")
    class Downloadable {

        @Test
        @DisplayName("路径为空不计覆盖")
        void blankPathDoesNotCover() {
            CoverageReport report = CALCULATOR.calculate(
                    List.of(kp(1, true)), List.of(projectCase(1L, 1L, "   ", 1024L)));

            assertThat(report.covered()).isZero();
            assertThat(report.rate()).isEqualTo(0.0);
            assertThat(report.uncovered()).hasSize(1);
        }

        @Test
        @DisplayName("0 字节（上传中断）不计覆盖")
        void zeroByteDoesNotCover() {
            CoverageReport report = CALCULATOR.calculate(
                    List.of(kp(1, true)), List.of(projectCase(1L, 1L, "cases/a.zip", 0L)));

            assertThat(report.covered()).isZero();
            assertThat(report.rate()).isEqualTo(0.0);
        }

        @Test
        @DisplayName("候选案例列表为空 → 全部未覆盖，但分母照算")
        void noCaseAtAll() {
            CoverageReport report = CALCULATOR.calculate(points(2), List.of());

            assertThat(report.covered()).isZero();
            assertThat(report.total()).isEqualTo(2);
            assertThat(report.rate()).isEqualTo(0.0);
        }
    }

    @Nested
    @DisplayName("不可计算显式（BI-12）")
    class Uncomputable {

        @Test
        @DisplayName("分母为 0（全部未关联标签）→ rate 为 null 且说明原因")
        void zeroDenominator() {
            CoverageReport report = CALCULATOR.calculate(
                    List.of(kp(1, false), kp(2, false)), List.of());

            assertThat(report.total()).isZero();
            assertThat(report.covered()).isZero();
            assertThat(report.rate()).isNull();
            assertThat(report.reason()).isEqualTo("基数为0");
            assertThat(report.computable()).isFalse();
        }

        @Test
        @DisplayName("完全没有技能点 → 同样是「基数为0」，不输出 0%")
        void emptyPoints() {
            CoverageReport report = CALCULATOR.calculate(List.of(), List.of());

            assertThat(report.rate()).isNull();
            assertThat(report.reason()).isEqualTo("基数为0");
        }
    }

    @Nested
    @DisplayName("入参防御与计数细节")
    class Inputs {

        @Test
        @DisplayName("技能点列表为 null 抛 IAE，不静默当空")
        void nullPointsRejected() {
            assertThatThrownBy(() -> CALCULATOR.calculate(null, List.of()))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("案例列表为 null 抛 IAE")
        void nullCasesRejected() {
            assertThatThrownBy(() -> CALCULATOR.calculate(List.of(kp(1, true)), null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("技能点无标识无法参与计数 → IAE（不静默算作未覆盖）")
        void pointWithoutIdRejected() {
            KnowledgePoint unsaved = new KnowledgePoint(null, 1L, codeOf(1), "技能点1",
                    List.of(new SkillTagRef(901L, TagType.COURSE)));

            assertThatThrownBy(() -> CALCULATOR.calculate(List.of(unsaved), List.of()))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("同一技能点重复出现在入参 → 分母只计一次")
        void duplicatePointCountedOnce() {
            List<KnowledgePoint> points = List.of(kp(1, true), kp(1, true));

            CoverageReport report = CALCULATOR.calculate(points, casesCovering(1, 1));

            assertThat(report.total()).isEqualTo(1);
            assertThat(report.covered()).isEqualTo(1);
        }

        @Test
        @DisplayName("案例挂在列表外的知识点上 → 不影响分子分母")
        void caseLinkedOutsideScopeIgnored() {
            CoverageReport report = CALCULATOR.calculate(
                    List.of(kp(1, true)), List.of(projectCase(1L, 999L, "cases/a.zip", 1024L)));

            assertThat(report.total()).isEqualTo(1);
            assertThat(report.covered()).isZero();
        }

        @Test
        @DisplayName("比率保留一位小数、四舍五入（1/3=33.3、2/3=66.7）")
        void rateRoundedToOneDecimal() {
            assertThat(CALCULATOR.calculate(points(3), casesCovering(1, 1)).rate()).isEqualTo(33.3);
            assertThat(CALCULATOR.calculate(points(3), casesCovering(1, 2)).rate()).isEqualTo(66.7);
        }

        @Test
        @DisplayName("覆盖率与分子分母自洽：rate = covered ÷ total × 100（只在一处四舍五入）")
        void rateAgreesWithCounts() {
            CoverageReport report = CALCULATOR.calculate(points(7), casesCovering(1, 5));

            assertThat(report.rate()).isCloseTo(5 * 100.0 / 7, within(0.05));
        }
    }

    // ---------------------------------------------------------------- fixtures

    /** 编码形如 {@code KP-GS-01}：前缀 2 位大写字母 + 序号 2 位（db-design §8.2）。 */
    private static String codeOf(int index) {
        String[] prefixes = {"GS", "SE", "DS", "AI", "NW", "CY"};
        int group = (index - 1) / 20;
        int seq = (index - 1) % 20 + 1;
        return String.format("KP-%s-%02d", prefixes[group], seq);
    }

    private static KnowledgePoint kp(int index, boolean tagged) {
        List<SkillTagRef> tags = tagged
                ? List.of(new SkillTagRef(900L + index, TagType.COURSE))
                : List.of();
        return new KnowledgePoint((long) index, 1L, codeOf(index), "技能点" + index, tags);
    }

    private static List<KnowledgePoint> points(int count) {
        List<KnowledgePoint> points = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            points.add(kp(i, true));
        }
        return points;
    }

    /** 生成覆盖 index 区间 {@code [from, to]} 的案例，每个案例只挂一个技能点。 */
    private static List<ProjectCase> casesCovering(int from, int to) {
        List<ProjectCase> cases = new ArrayList<>();
        for (int i = from; i <= to; i++) {
            cases.add(projectCase((long) i, (long) i, "cases/case-" + i + ".zip", 1024L));
        }
        return cases;
    }

    private static ProjectCase projectCase(Long caseId, Long knowledgePointId,
                                           String storagePath, long sizeBytes) {
        return new ProjectCase(caseId, "案例" + caseId, ProjectResourceType.DOCUMENT,
                "case-" + caseId + ".zip", storagePath, "application/zip", sizeBytes,
                "电商订单履约", 9L, UPLOADED_AT,
                List.of(new CaseKnowledgePoint(null, caseId, knowledgePointId)));
    }
}
