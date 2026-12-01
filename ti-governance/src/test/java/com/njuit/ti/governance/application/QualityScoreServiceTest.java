package com.njuit.ti.governance.application;

import com.njuit.ti.common.enums.QualityIssueType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.governance.domain.DqIssue;
import com.njuit.ti.governance.domain.QualityScorer;
import com.njuit.ti.governance.domain.repository.InMemoryDqIssueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link QualityScoreService} 的用例（tasks 3.2.7；SCN-02、REQ-08、AC-11、BI-12）。
 *
 * <p>三条判据：
 * <ol>
 *   <li><b>评分口径不在本类</b>——本类只取数与组装，结果必须与 {@link QualityScorer} 直算**逐值相等**
 *       （口径若被抄成第二份，两处迟早漂移，而漂移只表现为「分数偏低一点」）；</li>
 *   <li><b>下钻条数 = 分子</b>——同一记录缺 3 个字段只算 1 条记录，下钻也只能出现 1 次。
 *       按 issue 条数下钻会列出重复记录，用户数一遍发现「4 条问题」的清单有 6 行；</li>
 *   <li><b>分母 0 = 不可计算</b>——{@code value=null} + 原因，不是 0（BI-12）。</li>
 * </ol>
 */
@DisplayName("质量评分服务（3.2.7）")
class QualityScoreServiceTest {

    private static final long TASK = 77L;
    private static final QualityScorer.QualityWeight WEIGHT =
            new QualityScorer.QualityWeight(0.5, 0.3, 0.2);

    private InMemoryDqIssueRepository issues;
    private QualityScoreService service;

    @BeforeEach
    void setUp() {
        issues = new InMemoryDqIssueRepository(1000);
        service = new QualityScoreService(issues, new QualityScorer());
    }

    @Nested
    @DisplayName("评分")
    class Scoring {

        @Test
        @DisplayName("按三要素加权：99.6 / 99.8 / 99.9 → 综合 99.7")
        void computesWeightedTotal() {
            issues.saveAll(List.of(
                    issue(TASK, QualityIssueType.MISSING, 11L),
                    issue(TASK, QualityIssueType.MISSING, 12L),
                    issue(TASK, QualityIssueType.MISSING, 13L),
                    issue(TASK, QualityIssueType.MISSING, 14L),
                    issue(TASK, QualityIssueType.DUPLICATE, 21L),
                    issue(TASK, QualityIssueType.DUPLICATE, 22L),
                    issue(TASK, QualityIssueType.ABNORMAL, 31L)));

            QualityScorer.QualityReport report = service.score(TASK, WEIGHT);

            assertThat(report.dimension(QualityScorer.QualityDimension.COMPLETENESS).score()).isEqualTo(99.6);
            assertThat(report.dimension(QualityScorer.QualityDimension.DUPLICATE).score()).isEqualTo(99.8);
            assertThat(report.dimension(QualityScorer.QualityDimension.ANOMALY).score()).isEqualTo(99.9);
            assertThat(report.total()).isEqualTo(99.7);
            assertThat(report.computable()).isTrue();
        }

        @Test
        @DisplayName("与 QualityScorer 直算逐值相等（口径只在一处实现）")
        void equalsDirectScorerResult() {
            issues.saveAll(List.of(
                    issue(TASK, QualityIssueType.MISSING, 11L),
                    issue(TASK, QualityIssueType.ABNORMAL, 31L)));

            QualityScorer scorer = new QualityScorer();
            QualityScorer.QualityReport expected = scorer.score(issues.countQuality(TASK), WEIGHT);
            QualityScorer.QualityReport actual = service.score(TASK, WEIGHT);

            assertThat(actual.total()).isEqualTo(expected.total());
            assertThat(actual.dimensions()).extracting(QualityScorer.DimensionScore::score)
                    .containsExactlyElementsOf(expected.dimensions().stream()
                            .map(QualityScorer.DimensionScore::score).toList());
        }

        @Test
        @DisplayName("分母为 0：value=null + 原因，不是 0")
        void uncomputableWhenNothingInspected() {
            QualityScoreService empty = new QualityScoreService(
                    new InMemoryDqIssueRepository(0), new QualityScorer());

            QualityScorer.QualityReport report = empty.score(TASK, WEIGHT);

            assertThat(report.total()).isNull();
            assertThat(report.reason()).isNotBlank();
            assertThat(report.dimension(QualityScorer.QualityDimension.COMPLETENESS).score()).isNull();
            assertThat(report.dimension(QualityScorer.QualityDimension.COMPLETENESS).reason())
                    .isEqualTo("基数为0");
        }

        @Test
        @DisplayName("权重未配置：三要素照算、综合分为 null 并说明原因")
        void keepsDimensionsWhenWeightMissing() {
            issues.saveAll(List.of(issue(TASK, QualityIssueType.MISSING, 11L)));

            QualityScorer.QualityReport report = service.score(TASK, null);

            assertThat(report.total()).isNull();
            assertThat(report.reason()).contains("权重");
            assertThat(report.dimension(QualityScorer.QualityDimension.COMPLETENESS).score()).isNotNull();
        }

        @Test
        @DisplayName("任务 id 非正：40001")
        void rejectsNonPositiveTaskId() {
            assertThatThrownBy(() -> service.score(0L, WEIGHT))
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Nested
    @DisplayName("下钻")
    class Drilling {

        @Test
        @DisplayName("同一记录缺 3 个字段：下钻只出现 1 次，条数等于分子")
        void deduplicatesRecordIds() {
            issues.saveAll(List.of(
                    issue(TASK, QualityIssueType.MISSING, 11L, "enterpriseNameRaw"),
                    issue(TASK, QualityIssueType.MISSING, 11L, "titleNameRaw"),
                    issue(TASK, QualityIssueType.MISSING, 11L, "workCity"),
                    issue(TASK, QualityIssueType.MISSING, 12L, "salaryMin"),
                    issue(TASK, QualityIssueType.MISSING, 13L, "headcount"),
                    issue(TASK, QualityIssueType.MISSING, 14L, "education")));

            List<Long> recordIds = service.drillDown(TASK, QualityScorer.QualityDimension.COMPLETENESS);

            assertThat(recordIds).containsExactly(11L, 12L, 13L, 14L);
            assertThat(recordIds).hasSize(issues.countQuality(TASK).missingRecords());
        }

        @Test
        @DisplayName("维度映射：重复度取「重复」问题，不串到缺失")
        void mapsDimensionToIssueType() {
            issues.saveAll(List.of(
                    issue(TASK, QualityIssueType.MISSING, 11L),
                    issue(TASK, QualityIssueType.DUPLICATE, 21L)));

            assertThat(service.drillDown(TASK, QualityScorer.QualityDimension.DUPLICATE))
                    .containsExactly(21L);
        }

        @Test
        @DisplayName("无问题返回空列表；别的任务查不到")
        void returnsEmptyWhenNoIssues() {
            assertThat(service.drillDown(TASK, QualityScorer.QualityDimension.ANOMALY)).isEmpty();

            issues.saveAll(List.of(issue(TASK, QualityIssueType.ABNORMAL, 31L)));
            assertThat(service.drillDown(TASK + 1, QualityScorer.QualityDimension.ANOMALY)).isEmpty();
        }

        @Test
        @DisplayName("维度为空是编程错误：IAE")
        void rejectsNullDimension() {
            assertThatThrownBy(() -> service.drillDown(TASK, null))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    private static DqIssue issue(long taskId, QualityIssueType type, Long recordId) {
        return issue(taskId, type, recordId, "headcount");
    }

    private static DqIssue issue(long taskId, QualityIssueType type, Long recordId, String field) {
        return new DqIssue(null, taskId, null, type, "job_post", recordId, field,
                "字段缺失：" + field, null, null);
    }
}
