package com.njuit.ti.collection.infra.mapper;

import com.njuit.ti.collection.infra.po.SkillTagRefPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 候选标签只读查询（tasks 5.3.9；V13 授了 {@code SELECT ON skill_tag}）。
 *
 * <p><b>为什么单独一个 Mapper 而不复用治理域的仓储</b>：采集域只被允许读这张表的一小片
 * （启用中的外部技能标签），跨服务复用仓储会把「能读出什么」这件事交给另一个域的代码。
 * 一条 SQL 写在这里，边界一眼可见。
 *
 * <p>只取 {@code tag_type='外部技能标签'}：课程技能标签是**映射目标**，不是打标输入——
 * 若把课程标签也投进候选集，模型会直接产出标准口径标签，等于绕过 BI-10 的人工确认。
 */
@Mapper
public interface SkillTagQueryMapper {

    @Select("""
            SELECT id, name, name_norm, category
            FROM skill_tag
            WHERE tag_type = '外部技能标签' AND is_deleted = 0
            ORDER BY category, name
            """)
    List<SkillTagRefPO> findEnabledExternalTags();
}
