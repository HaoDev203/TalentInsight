package com.njuit.ti.resource.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** knowledge_point 的持久化对象（tasks 5.1.4）。 */
@TableName("knowledge_point")
public class KnowledgePointPO {

    @TableId(type = IdType.AUTO)
    public Long id;
    public Long courseId;
    /** 形如 KP-GE-01 */
    public String code;
    public String name;
    @TableField("is_deleted")
    public Integer isDeleted;
}
