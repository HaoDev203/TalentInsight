package com.njuit.ti.common.dedup;

import com.njuit.ti.common.enums.SourceChannel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 判重键与链接归一（tasks 2.4.2 的归一口径，2026-11-30 由 ti-collection 下沉至 ti-common）。
 *
 * <p>下沉的理由：采集侧 {@code DuplicateJudge} 与治理侧重复检测都要按
 * {@code (来源渠道, 原始链接)} 成键（AC-07/AC-08、plan 5.1），而 ArchUnit ① 禁止业务模块
 * 互相引用。口径只留一份，故落在 {@code ti-common}，两侧都调这里，不各写一套「差不多」的归一。
 */
@DisplayName("判重键 SourceKey（(来源渠道, 原始链接) 归一）")
class SourceKeyTest {

    @Test
    @DisplayName("同一链接的不同写法归一到同一键：空白、Host 大小写、默认端口、片段、尾斜杠")
    void equivalentUrlsCollapseToSameKey() {
        SourceKey canonical = SourceKey.of(SourceChannel.RECRUITMENT_PLATFORM,
                "https://jobs.example.com/post/1001").orElseThrow();

        for (String variant : new String[]{
                "  https://jobs.example.com/post/1001  ",
                "HTTPS://Jobs.Example.com/post/1001",
                "https://jobs.example.com:443/post/1001",
                "https://jobs.example.com/post/1001#apply",
                "https://jobs.example.com/post/1001/"}) {
            assertThat(SourceKey.of(SourceChannel.RECRUITMENT_PLATFORM, variant))
                    .as("写法「%s」应归一到同一键", variant)
                    .contains(canonical);
        }
    }

    @Test
    @DisplayName("查询串原样保留 → 不同查询串不是同一键（query 可能承载岗位标识，错合代价大于少合）")
    void queryStringIsPreserved() {
        SourceKey first = SourceKey.of(SourceChannel.RECRUITMENT_PLATFORM,
                "https://jobs.example.com/apply?job=1001").orElseThrow();
        SourceKey second = SourceKey.of(SourceChannel.RECRUITMENT_PLATFORM,
                "https://jobs.example.com/apply?job=1002").orElseThrow();

        assertThat(first).isNotEqualTo(second);
        assertThat(first.value()).isEqualTo("https://jobs.example.com/apply?job=1001");
    }

    @Test
    @DisplayName("渠道是键的一半：链接相同、渠道不同 → 键不同（uk_post_url 亦含渠道）")
    void channelIsPartOfKey() {
        SourceKey platform = SourceKey.of(SourceChannel.RECRUITMENT_PLATFORM,
                "https://jobs.example.com/post/1001").orElseThrow();
        SourceKey manual = SourceKey.of(SourceChannel.MANUAL_ENTRY,
                "https://jobs.example.com/post/1001").orElseThrow();

        assertThat(platform).isNotEqualTo(manual);
    }

    @Test
    @DisplayName("无链接 → 不可成键（empty，不是「不重复」）：接口接入靠 external_no 唯一键兜底")
    void blankUrlYieldsEmpty() {
        assertThat(SourceKey.of(SourceChannel.API_INTEGRATION, null)).isEmpty();
        assertThat(SourceKey.of(SourceChannel.API_INTEGRATION, "   ")).isEmpty();
    }

    @Test
    @DisplayName("无渠道 → 不可成键：渠道为 NULL 的帖本身不合法（DC-01），此处按不可判重处理")
    void nullChannelYieldsEmpty() {
        assertThat(SourceKey.of(null, "https://jobs.example.com/post/1001")).isEmpty();
    }

    @Test
    @DisplayName("不带 scheme 的链接原样保留，不被强行补全（不猜协议，避免把两类来源合成一帖）")
    void urlWithoutSchemeIsKeptAsIs() {
        SourceKey key = SourceKey.of(SourceChannel.MANUAL_ENTRY, "jobs.example.com/post/1001")
                .orElseThrow();

        assertThat(key.value()).isEqualTo("jobs.example.com/post/1001");
    }

    @Test
    @DisplayName("键自身拒收空值：渠道为空、取值为空白都抛 IAE（业务数据不合法，不是 NPE）")
    void keyRejectsBlankParts() {
        assertThatThrownBy(() -> new SourceKey(null, "x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SourceKey(SourceChannel.MANUAL_ENTRY, "  "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("键的取值去首尾空白后参与相等判断")
    void valueIsTrimmed() {
        assertThat(new SourceKey(SourceChannel.MANUAL_ENTRY, "  a  "))
                .isEqualTo(new SourceKey(SourceChannel.MANUAL_ENTRY, "a"));

        Optional<SourceKey> key = SourceKey.of(SourceChannel.MANUAL_ENTRY, "a ");
        assertThat(key).contains(new SourceKey(SourceChannel.MANUAL_ENTRY, "a"));
    }
}
