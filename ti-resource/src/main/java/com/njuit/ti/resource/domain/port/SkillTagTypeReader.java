package com.njuit.ti.resource.domain.port;

import com.njuit.ti.common.enums.TagType;

import java.util.Collection;
import java.util.Map;

/**
 * 技能标签类型读取端口（tasks 4.5.2 前置；D-18 两层标签、DC-06）。
 *
 * <p><b>为什么必须有。</b>{@code KnowledgePointRequest} 只带 `tagIds`，而领域要校验
 * 「只能关联**课程**技能标签」（挂外部标签会让锚点指向自己，覆盖关系成环）。没有这个端口，
 * 接口层只能给每个 id 硬填 {@link TagType#COURSE}——那样**校验永远通过**，DC-06 在边界上
 * 等于被关掉，只有领域单测还守着它。
 *
 * <p><b>为什么是「批量查类型」而不是「回传整个标签」。</b>本模块只需要 type 一列，
 * 回传实体会诱使后来者在 resource 模块里读写标签业务字段，而标签的归属是
 * `ti-governance`（业务模块之间零引用，ArchUnit 第 ① 条）。
 *
 * <p>取数落在 `skill_tag`；`ti_resource` 在本段（V2）尚无自有表、也未获该表授权，
 * 授权随 V3 段（1.3.11）一并给——登记见 tasks P-64。
 */
public interface SkillTagTypeReader {

    /**
     * 批量取类型。
     *
     * @param tagIds 标签 id 集合；空集合返回空 Map（不查库）
     * @return id → 类型；**缺失的键表示该标签不存在**，由调用方决定是 40001 还是 40401
     */
    Map<Long, TagType> types(Collection<Long> tagIds);
}
