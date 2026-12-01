package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.extract.ExtractRetryCandidate;
import com.njuit.ti.analysis.domain.extract.ExtractStateChange;
import com.njuit.ti.common.enums.SkillExtractState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 抽取失败退避（tasks 3.4.3/3.4.4；SCN-04、REQ-14、AC-19、BI-09、db-design DB-DV-05）。
 *
 * <p>本服务不算「帖子入库」——那一步在 3.4.1/首抽编排里已完成；它只把**失败帖**的下一次
 * 重试时刻算出来交给 3.4.14 回写。三态不合并：NO_CONTENT 是终态、不重试；
 * 第 5 次失败转人工（nextRetryAt=null）而不是静默丢弃，也不是落 0。
 */
class ExtractRetryServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-30T02:00:00Z");

    private ExtractRetryService service;

    @BeforeEach
    void setUp() {
        service = new ExtractRetryService(Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static ExtractRetryCandidate failed(long postId, int retryCount) {
        return new ExtractRetryCandidate(postId, SkillExtractState.NOT_EXTRACTED, retryCount);
    }

    @Test
    @DisplayName("首次失败：次数 0 → 1，下一次在 1 分钟后")
    void firstFailureBacksOffOneMinute() {
        List<ExtractStateChange> changes = service.planRetries(List.of(failed(1L, 0)));

        assertThat(changes).singleElement().satisfies(c -> {
            assertThat(c.postId()).isEqualTo(1L);
            assertThat(c.state()).isEqualTo(SkillExtractState.NOT_EXTRACTED);
            assertThat(c.retryCount()).isEqualTo(1);
            assertThat(c.nextRetryAt()).isEqualTo(NOW.plusSeconds(60));
        });
    }

    @Test
    @DisplayName("完整退避序列 1m / 5m / 30m / 2h，全部来自注入时钟")
    void backoffSequence() {
        List<ExtractStateChange> changes = service.planRetries(List.of(
                failed(1L, 0), failed(2L, 1), failed(3L, 2), failed(4L, 3)));

        assertThat(changes).extracting(ExtractStateChange::nextRetryAt)
                .containsExactly(NOW.plusSeconds(60), NOW.plusSeconds(300),
                        NOW.plusSeconds(1800), NOW.plusSeconds(7200));
    }

    @Test
    @DisplayName("第 5 次失败转人工：nextRetryAt 为 null，但保留状态与次数，不静默丢弃")
    void fifthFailureGoesManual() {
        List<ExtractStateChange> changes = service.planRetries(List.of(failed(1L, 4)));

        assertThat(changes).singleElement().satisfies(c -> {
            assertThat(c.retryCount()).isEqualTo(5);
            assertThat(c.nextRetryAt()).isNull();
            assertThat(c.state()).isEqualTo(SkillExtractState.NOT_EXTRACTED);
        });
    }

    @Test
    @DisplayName("超过 5 次的脏数据不继续退避，也不写回（由人工流程接管）")
    void alreadyManualIsNotRewritten() {
        assertThat(service.planRetries(List.of(failed(1L, 5), failed(2L, 8)))).isEmpty();
    }

    @Test
    @DisplayName("「无可抽取内容」是终态，不进入重试；已抽取也不重试")
    void onlyNotExtractedIsRetried() {
        List<ExtractStateChange> changes = service.planRetries(List.of(
                new ExtractRetryCandidate(1L, SkillExtractState.NO_CONTENT, 0),
                new ExtractRetryCandidate(2L, SkillExtractState.EXTRACTED, 0),
                failed(3L, 0)));

        assertThat(changes).extracting(ExtractStateChange::postId).containsExactly(3L);
    }

    @Test
    @DisplayName("空集返回空列表，不制造状态变更")
    void emptyCandidates() {
        assertThat(service.planRetries(List.of())).isEmpty();
    }
}
