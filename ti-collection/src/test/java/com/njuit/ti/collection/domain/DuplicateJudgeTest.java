package com.njuit.ti.collection.domain;

import com.njuit.ti.common.dedup.SourceKey;
import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.enums.SkillExtractState;
import com.njuit.ti.common.enums.SourceChannel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.4.1：判重键 {@code (来源渠道, 原始链接)}（plan 5.1，人类裁决「仅按 URL」）。
 *
 * <p>三条口径来自上游，不能凭「感觉对」改：
 * <ul>
 *   <li><b>AC-08 / BI-02 v2.0</b>：同一帖采 5 次 = <b>1 行</b>、{@code snapshot_version} 1→5。
 *       写成「1 帖 5 记录」是 {@code job_post_history} 时代的行为，该表已由 DB-CUT-08 裁撤；</li>
 *   <li><b>AC-07 / BI-03</b>：同企业同月同标准岗位下 3 个<b>不同</b>发布帖 = 3 个独立帖。
 *       这是「岗位需求人数 = 不同发布帖之和」的前提，判重层合并它会把人数算少；</li>
 *   <li><b>AC-04 / plan 5.1</b>：判重只看链接与渠道，<b>不看月份</b>——月份是聚合维度（BI-03），
 *       一旦进判重键，跨月重采的同一帖会被当成两条，需求人数翻倍。</li>
 * </ul>
 */
@DisplayName("2.4.1 发布帖判重（AC-04 / AC-07 / AC-08 · BI-02/BI-03 · plan 5.1）")
class DuplicateJudgeTest {

    private static final LocalDateTime PUBLISH = LocalDateTime.of(2026, 11, 20, 10, 0);
    private static final LocalDateTime COLLECT = LocalDateTime.of(2026, 11, 25, 9, 0);

    @Test
    @DisplayName("同渠道同链接 → 判为重复，并指认命中的既有帖")
    void sameChannelSameUrlIsDuplicate() {
        JobPost existing = post(SourceChannel.RECRUITMENT_PLATFORM, "https://jobs.example.com/post/1001", null);
        JobPost incoming = post(SourceChannel.RECRUITMENT_PLATFORM, "https://jobs.example.com/post/1001", null);

        assertThat(new DuplicateJudge().findDuplicate(incoming, List.of(existing)))
                .contains(existing);
    }

    @Test
    @DisplayName("链接归一后等价即重复：空白、Host 大小写、默认端口、片段、尾斜杠")
    void equivalentUrlsAreDuplicate() {
        DuplicateJudge judge = new DuplicateJudge();
        JobPost existing = post(SourceChannel.RECRUITMENT_PLATFORM, "https://Jobs.Example.com/a/1001", null);

        for (String variant : List.of(
                "  https://jobs.example.com/a/1001  ",
                "https://jobs.example.com:443/a/1001",
                "https://jobs.example.com/a/1001#apply",
                "https://jobs.example.com/a/1001/")) {
            assertThat(judge.findDuplicate(
                    post(SourceChannel.RECRUITMENT_PLATFORM, variant, null), List.of(existing)))
                    .as("变体 %s 应判为同一帖", variant)
                    .contains(existing);
        }
    }

    @Test
    @DisplayName("查询串不同 → 不判重（宁可少合不可错合：query 可能承载岗位标识）")
    void differentQueryIsNotDuplicate() {
        JobPost existing = post(SourceChannel.RECRUITMENT_PLATFORM, "https://jobs.example.com/post?id=1001", null);
        JobPost incoming = post(SourceChannel.RECRUITMENT_PLATFORM, "https://jobs.example.com/post?id=1002", null);

        assertThat(new DuplicateJudge().findDuplicate(incoming, List.of(existing))).isEmpty();
    }

    @Test
    @DisplayName("链接相同但渠道不同 → 不判重（渠道是键的一半，uk_post_url 亦含它）")
    void sameUrlDifferentChannelIsNotDuplicate() {
        JobPost existing = post(SourceChannel.RECRUITMENT_PLATFORM, "https://jobs.example.com/post/1001", null);
        JobPost incoming = post(SourceChannel.MANUAL_ENTRY, "https://jobs.example.com/post/1001", null);

        assertThat(new DuplicateJudge().findDuplicate(incoming, List.of(existing))).isEmpty();
    }

    @Test
    @DisplayName("AC-08：同一帖采 5 次 → 命中 5 次、入库仍是 1 行、快照版本 1→5")
    void fiveCollectionsKeepOneRowAndBumpSnapshotVersion() {
        DuplicateJudge judge = new DuplicateJudge();
        List<JobPost> stored = new ArrayList<>();
        stored.add(post(SourceChannel.RECRUITMENT_PLATFORM, "https://jobs.example.com/post/1001", null));

        int hits = 0;
        for (int i = 1; i <= 4; i++) {
            JobPost incoming = post(SourceChannel.RECRUITMENT_PLATFORM, "https://jobs.example.com/post/1001", null);
            Optional<JobPost> dup = judge.findDuplicate(incoming, stored);
            assertThat(dup).as("第 %d 次重采应命中", i + 1).isPresent();
            hits++;
            // 一帖一行：命中即覆盖更新，绝不 append（BI-02 v2.0，job_post_history 已裁撤）
            int at = stored.indexOf(dup.get());
            stored.set(at, dup.get().reCollected(COLLECT));
        }

        assertThat(hits).isEqualTo(4);
        assertThat(stored).hasSize(1);
        assertThat(stored.get(0).snapshotVersion()).isEqualTo(5);
    }

    @Test
    @DisplayName("AC-07：同企业同月同岗位 3 个不同链接 → 3 个独立帖，谁也不判重")
    void threeDistinctPostsInSameMonthAreNotDuplicates() {
        DuplicateJudge judge = new DuplicateJudge();
        List<JobPost> stored = new ArrayList<>();

        for (String url : List.of("https://a.example.com/1", "https://b.example.com/2", "https://c.example.com/3")) {
            JobPost incoming = post(SourceChannel.RECRUITMENT_PLATFORM, url, null);
            assertThat(judge.findDuplicate(incoming, stored)).as("%s 是独立帖", url).isEmpty();
            stored.add(incoming);
        }

        assertThat(stored).hasSize(3);
    }

    @Test
    @DisplayName("同一链接跨月重采仍判重复 → 判重键里没有月份（月份只在聚合层，BI-03）")
    void sameUrlInAnotherMonthIsStillDuplicate() {
        JobPost existing = post(SourceChannel.RECRUITMENT_PLATFORM, "https://jobs.example.com/post/1001", null,
                LocalDateTime.of(2026, 10, 20, 10, 0));
        JobPost incoming = post(SourceChannel.RECRUITMENT_PLATFORM, "https://jobs.example.com/post/1001", null,
                LocalDateTime.of(2026, 11, 20, 10, 0));

        assertThat(existing.statMonth()).isEqualTo("2026-10");
        assertThat(incoming.statMonth()).isEqualTo("2026-11");
        assertThat(new DuplicateJudge().findDuplicate(incoming, List.of(existing))).contains(existing);
    }

    @Nested
    @DisplayName("只按 URL：无链接的帖不进判重，交唯一索引兜底")
    class UrlOnlyPolicy {

        @Test
        @DisplayName("仅外部记录号的接口帖 → 不可判重（canJudge=false），不抛异常也不误判重复")
        void postWithoutUrlIsNotJudged() {
            DuplicateJudge judge = new DuplicateJudge();
            JobPost apiPost = post(SourceChannel.API_INTEGRATION, null, "EXT-0001");
            JobPost sameExtNo = post(SourceChannel.API_INTEGRATION, null, "EXT-0001");

            // 不可判重 ≠ 不重复：接口接入靠 uk_post_ext (channel, external_no) 在入库时兜底（P-18）
            assertThat(judge.canJudge(apiPost)).isFalse();
            assertThat(judge.findDuplicate(sameExtNo, List.of(apiPost))).isEmpty();
        }

        @Test
        @DisplayName("批次里混有无链接帖时，有链接的仍正常判重")
        void mixOfUrlAndNonUrlPosts() {
            DuplicateJudge judge = new DuplicateJudge();
            JobPost noUrl = post(SourceChannel.API_INTEGRATION, null, "EXT-0001");
            JobPost withUrl = post(SourceChannel.RECRUITMENT_PLATFORM, "https://jobs.example.com/post/1", null);

            JobPost incoming = post(SourceChannel.RECRUITMENT_PLATFORM, "https://jobs.example.com/post/1#x", null);
            assertThat(judge.findDuplicate(incoming, List.of(noUrl, withUrl))).contains(withUrl);
        }
    }

    @Nested
    @DisplayName("粒度只由策略决定（OI-19 裁决后仅换实现）")
    class PolicyIsSwappable {

        @Test
        @DisplayName("换成忽略渠道的策略 → 跨渠道同链接也判重（证明键规则不在判重器里）")
        void replacingPolicyChangesGranularity() {
            DuplicateJudge.DedupPolicy channelBlind = post ->
                    Optional.ofNullable(post.sourceUrl())
                            .map(url -> new SourceKey(SourceChannel.RECRUITMENT_PLATFORM, url));
            DuplicateJudge judge = new DuplicateJudge(channelBlind);

            JobPost existing = post(SourceChannel.MANUAL_ENTRY, "https://jobs.example.com/post/1001", null);
            JobPost incoming = post(SourceChannel.RECRUITMENT_PLATFORM, "https://jobs.example.com/post/1001", null);

            // 默认策略下不重复（上一条用例已断言），换策略后重复 —— 差异完全来自策略
            assertThat(new DuplicateJudge().findDuplicate(incoming, List.of(existing))).isEmpty();
            assertThat(judge.findDuplicate(incoming, List.of(existing))).contains(existing);
        }

        @Test
        @DisplayName("默认策略是帖级 PostLevelPolicy；空策略拒收（IAE 而非 NPE）")
        void defaultPolicyAndNullGuard() {
            assertThat(new DuplicateJudge().policy()).isInstanceOf(DuplicateJudge.PostLevelPolicy.class);
            assertThatThrownBy(() -> new DuplicateJudge(null))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    private static JobPost post(SourceChannel channel, String url, String externalNo) {
        return post(channel, url, externalNo, PUBLISH);
    }

    private static JobPost post(SourceChannel channel, String url, String externalNo, LocalDateTime publishTime) {
        return new JobPost(1L, 10L, channel, url, externalNo, publishTime, COLLECT,
                "南京某科技有限公司", "Java 开发工程师", "南京",
                3, 15, 25, EducationLevel.BACHELOR, ExperienceLevel.ONE_TO_THREE_YEARS,
                "负责后端服务开发。", SkillExtractState.NOT_EXTRACTED, 1);
    }
}
