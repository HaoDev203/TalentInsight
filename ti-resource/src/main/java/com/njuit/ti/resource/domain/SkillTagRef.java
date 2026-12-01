package com.njuit.ti.resource.domain;

import com.njuit.ti.common.enums.TagType;

/**
 * 技能标签的轻量投影（仅 id 与类型），供 {@link KnowledgePoint} 校验「关联标签必须是课程标签」。
 *
 * <p>为什么不直接引用 {@code ti-governance} 的 {@code SkillTag} 实体：业务模块之间**零引用**
 * （ArchUnit 第 ① 条），跨模块只允许走 {@code common} 里的共享类型与视图查询。
 * 本记录只携带校验所需的最小信息，不复制标签的业务行为。
 *
 * <p>{@link TagType} 位于 {@code common.enums}，是两模块共用的词汇，因此可以安全引用。
 */
public record SkillTagRef(Long id, TagType type) {

    public SkillTagRef {
        if (id == null) {
            throw new IllegalArgumentException("标签标识不能为空");
        }
        if (type == null) {
            throw new IllegalArgumentException("标签类型不能为空");
        }
    }
}
