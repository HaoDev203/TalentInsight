package com.njuit.ti.collection.domain;

import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.enums.SkillExtractState;
import com.njuit.ti.common.enums.SourceChannel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.2.7：来源三要素缺一即非法（DC-01）、发布时间不得晚于采集时间、
 * {@code headcount} 缺失记空值不落 0、快照版本 ≥ 1。
 *
 * <p>「缺失记空值」是 DC-07 的要求：数值列没有「未标注」这个枚举值可承载，
 * 强行非空只能填 0，而 0 与「没填」在聚合时不可区分——需求人数会被少算成 0。
 *
 * <p>本类**不含** {@code JobPostHistory}：{@code job_post_history} 已由 DB-CUT-08 裁撤，
 * BI-02 改为「一帖一行、重复采集覆盖更新」，快照版本在主表上自增（tasks 2.2.8 已按此订正）。
 */
@DisplayName("2.2.7 发布帖（spec B.4 · DC-01 · BI-01）")
class JobPostTest {

    private static final LocalDateTime PUBLISH = LocalDateTime.of(2026, 11, 20, 10, 0);
    private static final LocalDateTime COLLECT = LocalDateTime.of(2026, 11, 25, 9, 0);

    @Test
    @DisplayName("来源三要素：渠道 + 采集时间 + (链接或外部号)，缺一即非法（DC-01）")
    void sourceTripleIsMandatory() {
        // 有链接
        assertThat(post(SourceChannel.RECRUITMENT_PLATFORM, "https://example.com/a/1", null).sourceUrl())
                .isEqualTo("https://example.com/a/1");
        // 接口接入无链接，用外部号替代
        assertThat(post(SourceChannel.API_INTEGRATION, null, "EXT-0001").externalNo())
                .isEqualTo("EXT-0001");
        // 链接与外部号都缺 → 拒绝
        assertThatThrownBy(() -> post(SourceChannel.RECRUITMENT_PLATFORM, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        // 来源渠道为空 → 拒绝
        assertThatThrownBy(() -> post(null, "https://example.com/a/1", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("发布时间不得晚于采集时间（ck_post_14）")
    void publishTimeMustNotBeAfterCollectTime() {
        assertThatThrownBy(() -> withTimes(COLLECT.plusHours(1), COLLECT))
                .isInstanceOf(IllegalArgumentException.class);
        // 同一时刻允许
        assertThat(withTimes(COLLECT, COLLECT).originalPublishTime()).isEqualTo(COLLECT);
    }

    @Test
    @DisplayName("headcount 缺失记 null，不落 0；0 与负数被拒（DC-07）")
    void headcountMissingIsNullNotZero() {
        assertThat(post(SourceChannel.RECRUITMENT_PLATFORM, "https://example.com/a/1", null).headcount())
                .isNull();
        assertThatThrownBy(() -> withHeadcount(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> withHeadcount(-1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(withHeadcount(3).headcount()).isEqualTo(3);
    }

    @Test
    @DisplayName("薪资双列同空同非空，且下限 ≤ 上限（ck_post_16）")
    void salaryPairIsAtomic() {
        assertThat(post(SourceChannel.RECRUITMENT_PLATFORM, "https://example.com/a/1", null).salaryMin())
                .isNull();
        assertThatThrownBy(() -> withSalary(10000, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> withSalary(null, 20000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> withSalary(20000, 10000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(withSalary(10000, 20000).salaryMax()).isEqualTo(20000);
    }

    @Test
    @DisplayName("快照版本 ≥ 1（ck_post_20）")
    void snapshotVersionAtLeastOne() {
        assertThatThrownBy(() -> withSnapshotVersion(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(withSnapshotVersion(2).snapshotVersion()).isEqualTo(2);
    }

    @Test
    @DisplayName("statMonth 由发布时间派生（不接受外部传值）")
    void statMonthDerivedFromPublishTime() {
        assertThat(post(SourceChannel.RECRUITMENT_PLATFORM, "https://example.com/a/1", null).statMonth())
                .isEqualTo("2026-11");
        // 跨月：发布时间 2026-12-31，采集在次年 1 月，月份仍取发布时间
        JobPost jobPost = new JobPost(1L, 10L, SourceChannel.RECRUITMENT_PLATFORM,
                "https://example.com/a/1", null,
                LocalDateTime.of(2026, 12, 31, 23, 0), LocalDateTime.of(2027, 1, 1, 8, 0),
                "某公司", "Java 开发", "南京", null, null, null,
                EducationLevel.BACHELOR, ExperienceLevel.ONE_TO_THREE_YEARS,
                "JD 正文", SkillExtractState.NOT_EXTRACTED, 1);
        assertThat(jobPost.statMonth()).isEqualTo("2026-12");
    }

    private static JobPost post(SourceChannel channel, String sourceUrl, String externalNo) {
        return new JobPost(1L, 10L, channel, sourceUrl, externalNo, PUBLISH, COLLECT,
                "某公司", "Java 开发", "南京", null, null, null,
                EducationLevel.BACHELOR, ExperienceLevel.ONE_TO_THREE_YEARS,
                "JD 正文", SkillExtractState.NOT_EXTRACTED, 1);
    }

    private static JobPost withTimes(LocalDateTime publish, LocalDateTime collect) {
        return new JobPost(1L, 10L, SourceChannel.RECRUITMENT_PLATFORM, "https://example.com/a/1", null,
                publish, collect, "某公司", "Java 开发", "南京", null, null, null,
                EducationLevel.BACHELOR, ExperienceLevel.ONE_TO_THREE_YEARS,
                "JD 正文", SkillExtractState.NOT_EXTRACTED, 1);
    }

    private static JobPost withHeadcount(int headcount) {
        return new JobPost(1L, 10L, SourceChannel.RECRUITMENT_PLATFORM, "https://example.com/a/1", null,
                PUBLISH, COLLECT, "某公司", "Java 开发", "南京", headcount, null, null,
                EducationLevel.BACHELOR, ExperienceLevel.ONE_TO_THREE_YEARS,
                "JD 正文", SkillExtractState.NOT_EXTRACTED, 1);
    }

    private static JobPost withSalary(Integer min, Integer max) {
        return new JobPost(1L, 10L, SourceChannel.RECRUITMENT_PLATFORM, "https://example.com/a/1", null,
                PUBLISH, COLLECT, "某公司", "Java 开发", "南京", null, min, max,
                EducationLevel.BACHELOR, ExperienceLevel.ONE_TO_THREE_YEARS,
                "JD 正文", SkillExtractState.NOT_EXTRACTED, 1);
    }

    private static JobPost withSnapshotVersion(int version) {
        return new JobPost(1L, 10L, SourceChannel.RECRUITMENT_PLATFORM, "https://example.com/a/1", null,
                PUBLISH, COLLECT, "某公司", "Java 开发", "南京", null, null, null,
                EducationLevel.BACHELOR, ExperienceLevel.ONE_TO_THREE_YEARS,
                "JD 正文", SkillExtractState.NOT_EXTRACTED, version);
    }
}
