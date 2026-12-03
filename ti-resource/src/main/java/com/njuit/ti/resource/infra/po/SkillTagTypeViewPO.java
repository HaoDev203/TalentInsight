package com.njuit.ti.resource.infra.po;

import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 视图 {@code v_skill_tag_type_for_resource} 的只读投影（tasks 5.1.4）。
 *
 * <p>只有两列：知识点挂标签前要确认「目标是课程技能标签」，除此之外不需要知道标签的任何信息。
 * ti_resource 对 {@code skill_tag} 表**没有任何权限**（plan 4.1 规则 2），读通道只能走视图。
 */
@TableName("v_skill_tag_type_for_resource")
public class SkillTagTypeViewPO {

    public Long skillTagId;
    /** TagType.code()：课程技能标签 / 外部技能标签 */
    public String tagType;
}
