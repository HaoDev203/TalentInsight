package com.njuit.ti.governance.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** std_position 的持久化对象（tasks 5.1.2）。is_ai_related 三态：1/0/NULL（D-35）。 */
@TableName("std_position")
public class StandardPositionPO {

    @TableId(type = IdType.AUTO)
    public Long id;
    public String name;
    public String nameNorm;
    /** PositionCategory.code() */
    public String category;
    public Integer isAiRelated;
    /** PositionStatus.code() */
    public String status;
    /** PositionCreatedSource.code() */
    public String createdSource;
    @TableField("is_deleted")
    public Integer isDeleted;
}
