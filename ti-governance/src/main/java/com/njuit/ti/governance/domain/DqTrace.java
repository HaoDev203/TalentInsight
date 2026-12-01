package com.njuit.ti.governance.domain;

import java.util.Optional;

/**
 * 台账条目的溯源结果（AC-12 的「该记录仍可溯源到原始出处」；tasks 3.2.9）。
 *
 * <p><b>为什么把「问题」与「帖子」放在一起返回。</b>台账页要同时回答两件事：「这条问题是什么、
 * 谁怎么处理的」与「它出自哪条采集记录、从哪个渠道、什么时候采的、原始出处在哪」。
 * 拆成两次调用会让前端在两次查询之间遇到「帖子已被覆盖更新」的窗口，看到的渠道与采集时间不是同一版。
 *
 * <p><b>{@code post} 可以为空，且这是正常情况。</b>重复问题的 {@code record_id} 按 db-design §6.2.5
 * 的约定是 NULL（指向「保留帖」而非具体某条），此时能查到问题本身、但落不到单条帖子。
 * 用 {@link #traceable()} 显式回答，而不是让调用方从 {@code null} 猜——
 * 「查不到」与「这类问题本就没有单条记录」是两件事，前者是故障，后者是设计。
 *
 * <p>对应 tasks 3.2.9。
 */
public record DqTrace(DqIssue issue, Optional<PostRecord> post) {

    public DqTrace {
        if (issue == null) {
            throw new IllegalArgumentException("台账问题不能为空");
        }
        post = post == null ? Optional.empty() : post;
    }

    /** 能否落到一条具体的发布帖（重复问题为 false）。 */
    public boolean traceable() {
        return post.isPresent();
    }

    /** 溯源三要素；不可回溯时为空。 */
    public Optional<PostRecord.Provenance> provenance() {
        return post.map(PostRecord::provenance);
    }
}
