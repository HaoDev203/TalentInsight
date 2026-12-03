package com.njuit.ti.resource.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * kp_skill_tag 的持久化对象（tasks 5.1.4）。
 *
 * <p><b>刻意没有 isDeleted</b>：这是一张纯关联表，DDL 里没有 is_deleted 列，
 * 解除关联只能物理删除——而运行账号没有 DELETE 授权（plan 4.1 规则 3）。
 * 该矛盾已在 tasks.md 登记，当前实现只做「补关联」，不做「撤关联」。
 */
@TableName("kp_skill_tag")
public class KpSkillTagPO {

    @TableId(type = IdType.AUTO)
    public Long id;
    public Long knowledgePointId;
    public Long skillTagId;
}
