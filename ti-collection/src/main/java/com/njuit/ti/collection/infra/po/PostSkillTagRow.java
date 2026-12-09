package com.njuit.ti.collection.infra.po;

/**
 * 待写入的一条「帖子—技能标签」关联（tasks 5.3.10）。
 *
 * <p>只承载 {@code post_skill_tag} 的三个业务列：帖子、标签、命中原文片段。
 * {@code mention_count} 固定 1、{@code extract_source} 固定「系统抽取」、校正三列恒空——
 * 它们不是本次写入的可变部分，做成字段只会让人以为打标能改校正信息（那是人工校正的职权，REQ-16）。
 */
public class PostSkillTagRow {

    public Long postId;
    public Long skillTagId;
    public String evidenceText;

    public PostSkillTagRow() {
    }

    public PostSkillTagRow(Long postId, Long skillTagId, String evidenceText) {
        this.postId = postId;
        this.skillTagId = skillTagId;
        this.evidenceText = evidenceText;
    }
}
