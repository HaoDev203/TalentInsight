package com.njuit.ti.collection.domain;

import com.njuit.ti.common.dedup.SourceKey;

import java.util.Collection;
import java.util.Optional;

/**
 * 发布帖判重器（tasks 2.4.1 / 2.4.2 · AC-04 · plan 5.1）。
 *
 * <p>判重键为 {@code (来源渠道, 原始链接)}，<b>只按链接</b>——这是人类裁决「仅按 URL」的口径，
 * 也是 plan 5.1「以 {@code (source_channel, source_url)} 判重」的直译。
 *
 * <p>三条边界，都是踩过的坑：
 * <ol>
 *   <li><b>不看月份</b>。月份是聚合维度（BI-03「需求人数 = 不同发布帖之和」），一旦进键，
 *       跨月重采的同一帖会被判成两条，人数直接翻倍；</li>
 *   <li><b>不合并同月同岗的不同帖</b>。AC-07 要求同企业同月同标准岗位下 3 个不同帖算 3 个独立帖，
 *       判重层做「同岗合并」会让 AC-07 永远失败；</li>
 *   <li><b>无链接的帖不进判重</b>。{@code source_url} 允许为空（{@code ck_post_80} 只要求它与
 *       {@code external_no} 至少填一个），此时键无法成形，返回「不可判重」而不是「不重复」——
 *       接口接入（{@code API_INTEGRATION}）靠 {@code uk_post_ext (source_channel, external_no)}
 *       在入库时兜底，见 P-18。</li>
 * </ol>
 *
 * <p>粒度只由 {@link DedupPolicy} 决定，本类只做键比对：OI-19 若裁定改成日级粒度，换一个策略即可，
 * 不改本类。**换之前必须先改 AC-07**——AC-07 现在把「同月不同帖不合并」写成了验收条件。
 *
 * <p><b>键与归一口径不在本类。</b>{@code (来源渠道, 原始链接)} 的归一与成键是
 * {@link SourceKey}（{@code ti-common}）的职责：治理侧的重复检测（3.2.4）要按同一口径判重，
 * 而模块间零类引用，故口径只留一份放在公共模块。本类只剩「怎么比」与「粒度由谁定」。
 *
 * <p>策略作为嵌套类型放在同一文件，对应 tasks 2.4.2「{@code domain/} 下 1 文件」；
 * 与 {@code SeparationOfDutyValidator} 用嵌套枚举承载约束表是同一手法。
 */
public final class DuplicateJudge {

    /** 判重粒度策略：给定帖子，产出它的判重键；无法判重时返回 {@link Optional#empty()}。 */
    @FunctionalInterface
    public interface DedupPolicy {

        Optional<SourceKey> keyOf(JobPost post);

        default String name() {
            return getClass().getSimpleName();
        }
    }

    /**
     * 默认策略：帖级 + 链接归一。
     *
     * <p>归一只做「同一链接的不同写法」这一件事，实现见 {@link SourceKey#of}；
     * 本策略只负责把帖子的两个来源字段交给它。
     */
    public static final class PostLevelPolicy implements DedupPolicy {

        @Override
        public Optional<SourceKey> keyOf(JobPost post) {
            return SourceKey.of(post.sourceChannel(), post.sourceUrl());
        }

        @Override
        public String name() {
            return "PostLevelPolicy";
        }
    }

    private final DedupPolicy policy;

    /** 默认使用 {@link PostLevelPolicy}。 */
    public DuplicateJudge() {
        this(new PostLevelPolicy());
    }

    public DuplicateJudge(DedupPolicy policy) {
        if (policy == null) {
            throw new IllegalArgumentException("判重策略不能为空");
        }
        this.policy = policy;
    }

    public DedupPolicy policy() {
        return policy;
    }

    /**
     * 该帖能否判重。
     *
     * <p>{@code false} 表示「判不了」，不是「不重复」：调用方应直接入库，由唯一索引兜底。
     */
    public boolean canJudge(JobPost post) {
        return policy.keyOf(post).isPresent();
    }

    /**
     * 在既有帖中找同键的一条。
     *
     * @return 命中的既有帖；不可判重或未命中时为空
     */
    public Optional<JobPost> findDuplicate(JobPost incoming, Collection<JobPost> existing) {
        if (incoming == null) {
            throw new IllegalArgumentException("待判重的帖子不能为空");
        }
        if (existing == null || existing.isEmpty()) {
            return Optional.empty();
        }
        Optional<SourceKey> key = policy.keyOf(incoming);
        if (key.isEmpty()) {
            return Optional.empty();
        }
        SourceKey target = key.get();
        for (JobPost candidate : existing) {
            if (candidate == null) {
                continue;
            }
            if (policy.keyOf(candidate).filter(target::equals).isPresent()) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }
}
