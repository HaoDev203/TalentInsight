package com.njuit.ti.governance.application;

import com.njuit.ti.common.enums.NormalizeMode;
import com.njuit.ti.common.enums.PositionCategory;
import com.njuit.ti.common.enums.PositionCreatedSource;
import com.njuit.ti.common.enums.PositionStatus;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.governance.domain.JobTitle;
import com.njuit.ti.governance.domain.NormalizeMatcher;
import com.njuit.ti.governance.domain.StandardPosition;
import com.njuit.ti.governance.domain.repository.InMemoryJobTitleRepository;
import com.njuit.ti.governance.domain.repository.InMemoryStandardPositionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link NormalizeService} 的用例（tasks 3.2.1；SCN-02、REQ-05、AC-06、BI-04）。
 *
 * <p>两条主线：
 * <ol>
 *   <li><b>建议要「有或明确没有」</b>——50 条待归一里，每条要么带建议，要么带一条可展示的
 *       无建议原因。既不能留空让界面显示「加载中」，也不能硬凑一个最近项把错误固化进岗位库；</li>
 *   <li><b>确认是条件写入</b>——两个管理员同时确认同一条时，后到的必须是失败方（40901），
 *       而不是静默覆盖前者的选择。</li>
 * </ol>
 *
 * <p>BI-04 的「未归一不生成月度需求/不进排行」不在本类验证：那是 analysis 侧取数条件，
 * 本类只保证「未确认时 {@code stdPositionId} 仍为空」这个前置事实。
 */
@DisplayName("归一服务（3.2.1）")
class NormalizeServiceTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 30, 10, 0);

    private InMemoryJobTitleRepository jobTitles;
    private InMemoryStandardPositionRepository positions;
    private NormalizeService service;

    @BeforeEach
    void setUp() {
        jobTitles = new InMemoryJobTitleRepository();
        positions = new InMemoryStandardPositionRepository();
        positions.insert(position("Java 开发工程师"));
        positions.insert(position("前端开发工程师"));
        positions.insert(position("数据分析师"));
        service = new NormalizeService(jobTitles, positions, new NormalizeMatcher(), candidates());
    }

    @Nested
    @DisplayName("建议")
    class Suggesting {

        @Test
        @DisplayName("50 条待归一：每条都有建议或明确原因，不硬凑")
        void givesSuggestionOrExplicitReasonForEveryPending() {
            for (int i = 0; i < 25; i++) {
                jobTitles.insert("Java 开发工程师", 100L + i);
            }
            for (int i = 0; i < 25; i++) {
                jobTitles.insert("行政专员", 200L + i);
            }

            List<NormalizeService.PendingSuggestion> suggestions = service.suggestPending(null, 0, 50).items();

            assertThat(suggestions).hasSize(50);
            assertThat(suggestions)
                    .allSatisfy(s -> assertThat(s.hasSuggestion() || s.noMatchReason() != null)
                            .as("第 %d 条既无建议又无原因", s.titleId())
                            .isTrue());
            assertThat(suggestions.stream().filter(NormalizeService.PendingSuggestion::hasSuggestion).count())
                    .as("25 条 Java 开发工程师应命中")
                    .isEqualTo(25);
            assertThat(suggestions.stream()
                    .filter(s -> !s.hasSuggestion())
                    .map(NormalizeService.PendingSuggestion::noMatchReason))
                    .as("无建议的 25 条必须逐条给原因")
                    .hasSize(25)
                    .allSatisfy(reason -> assertThat(reason).contains("未命中"));
        }

        @Test
        @DisplayName("精确名命中：一条建议、依据可解释")
        void hitsExactName() {
            jobTitles.insert("Java 开发工程师", 1L);

            NormalizeService.PendingSuggestion suggestion = service.suggestPending(null, 0, 10).items().get(0);

            assertThat(suggestion.matches()).hasSize(1);
            NormalizeMatcher.Match match = suggestion.matches().get(0);
            assertThat(match.positionId()).isEqualTo(1L);
            assertThat(match.positionName()).isEqualTo("Java 开发工程师");
            assertThat(match.reason().source()).isEqualTo(NormalizeMatcher.MatchReason.Source.EXACT);
            assertThat(match.reason().describe()).contains("精确名");
        }

        @Test
        @DisplayName("别名命中：依据写明是哪个别名")
        void hitsAlias() {
            jobTitles.insert("Java 开发", 1L);

            NormalizeMatcher.Match match = service.suggestPending(null, 0, 10).items().get(0).matches().get(0);

            assertThat(match.positionId()).isEqualTo(1L);
            assertThat(match.reason().source()).isEqualTo(NormalizeMatcher.MatchReason.Source.ALIAS);
            assertThat(match.reason().describe()).contains("别名「Java 开发」");
        }

        @Test
        @DisplayName("关键词命中：可多条，按贴合度降序")
        void hitsKeyword() {
            jobTitles.insert("资深数据分析专家", 1L);

            List<NormalizeMatcher.Match> matches = service.suggestPending(null, 0, 10).items().get(0).matches();

            assertThat(matches).isNotEmpty();
            assertThat(matches.get(0).reason().source())
                    .isEqualTo(NormalizeMatcher.MatchReason.Source.KEYWORD);
            assertThat(matches).isSortedAccordingTo(
                    (a, b) -> Double.compare(b.score(), a.score()));
        }

        @Test
        @DisplayName("无命中：空建议 + 原因，不返回最近项")
        void doesNotFabricateSuggestion() {
            jobTitles.insert("行政专员", 1L);

            NormalizeService.PendingSuggestion suggestion = service.suggestPending(null, 0, 10).items().get(0);

            assertThat(suggestion.matches()).isEmpty();
            assertThat(suggestion.hasSuggestion()).isFalse();
            assertThat(suggestion.noMatchReason()).isNotBlank();
        }

        @Test
        @DisplayName("建议阶段不写库：职位仍是未归一并留在队列里")
        void doesNotWriteDuringSuggest() {
            JobTitle pending = jobTitles.insert("Java 开发工程师", 1L);

            service.suggestPending(null, 0, 10).items();

            JobTitle after = jobTitles.findById(pending.id()).orElseThrow();
            assertThat(after.isNormalized()).isFalse();
            assertThat(after.stdPositionId()).isNull();
            assertThat(jobTitles.findPendingNormalize(null, 0, 10).items()).hasSize(1);
        }

        @Test
        @DisplayName("空队列返回空列表")
        void returnsEmptyForEmptyQueue() {
            assertThat(service.suggestPending(null, 0, 10).items()).isEmpty();
        }

        @Test
        @DisplayName("取数条数非正：40001")
        void rejectsNonPositiveLimit() {
            assertThatThrownBy(() -> service.suggestPending(null, 0, 0).items())
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.PARAM_INVALID));
        }
    }

    @Nested
    @DisplayName("确认")
    class Confirming {

        @Test
        @DisplayName("采纳系统建议：写目标岗位与三条留痕，方式记「系统建议采纳」")
        void writesTargetAndTracesWhenTakingSuggestion() {
            JobTitle pending = jobTitles.insert("Java 开发", 1L);

            service.confirm(pending.id(), 1L, 7L, AT);

            JobTitle after = jobTitles.findById(pending.id()).orElseThrow();
            assertThat(after.stdPositionId()).isEqualTo(1L);
            assertThat(after.normalizeMode()).isEqualTo(NormalizeMode.SYSTEM_SUGGESTION);
            assertThat(after.normalizedBy()).isEqualTo(7L);
            assertThat(after.normalizedAt()).isEqualTo(AT);
            assertThat(after.isNormalized()).isTrue();
        }

        @Test
        @DisplayName("改选非建议岗位：方式记「人工指定」")
        void marksManualWhenChoosingAnotherPosition() {
            JobTitle pending = jobTitles.insert("Java 开发", 1L);

            service.confirm(pending.id(), 2L, 7L, AT);

            assertThat(jobTitles.findById(pending.id()).orElseThrow().normalizeMode())
                    .isEqualTo(NormalizeMode.MANUAL);
        }

        @Test
        @DisplayName("确认后离开待归一队列")
        void leavesPendingQueueAfterConfirm() {
            JobTitle pending = jobTitles.insert("Java 开发", 1L);

            service.confirm(pending.id(), 1L, 7L, AT);

            assertThat(jobTitles.findPendingNormalize(null, 0, 10).items()).isEmpty();
        }

        @Test
        @DisplayName("重复确认：40901，且不覆盖前一次的选择与留痕")
        void rejectsSecondConfirmWithoutOverwriting() {
            JobTitle pending = jobTitles.insert("Java 开发", 1L);
            service.confirm(pending.id(), 1L, 7L, AT);

            assertThatThrownBy(() -> service.confirm(pending.id(), 2L, 8L, AT.plusHours(1)))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.STATE_CONFLICT));

            JobTitle after = jobTitles.findById(pending.id()).orElseThrow();
            assertThat(after.stdPositionId()).as("后到者不得覆盖").isEqualTo(1L);
            assertThat(after.normalizedBy()).isEqualTo(7L);
        }

        @Test
        @DisplayName("目标岗位不存在：40001")
        void rejectsUnknownPosition() {
            JobTitle pending = jobTitles.insert("Java 开发", 1L);

            assertThatThrownBy(() -> service.confirm(pending.id(), 999L, 7L, AT))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.PARAM_INVALID));
        }

        @Test
        @DisplayName("职位不存在：40001")
        void rejectsUnknownTitle() {
            assertThatThrownBy(() -> service.confirm(999L, 1L, 7L, AT))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.PARAM_INVALID));
        }

        @Test
        @DisplayName("确认时间缺失：40001")
        void rejectsMissingTime() {
            JobTitle pending = jobTitles.insert("Java 开发", 1L);

            assertThatThrownBy(() -> service.confirm(pending.id(), 1L, 7L, null))
                    .isInstanceOf(BusinessException.class);
        }
    }

    private static StandardPosition position(String name) {
        return new StandardPosition(null, name, PositionCategory.SOFTWARE, null,
                PositionStatus.ACTIVE, PositionCreatedSource.SYSTEM_BASELINE);
    }

    private static List<NormalizeMatcher.Candidate> candidates() {
        return List.of(
                new NormalizeMatcher.Candidate(1L, "Java 开发工程师",
                        List.of("Java 开发"), List.of("java")),
                new NormalizeMatcher.Candidate(2L, "前端开发工程师",
                        List.of("Web 前端"), List.of("前端")),
                new NormalizeMatcher.Candidate(3L, "数据分析师",
                        List.of(), List.of("数据分析")));
    }
}
