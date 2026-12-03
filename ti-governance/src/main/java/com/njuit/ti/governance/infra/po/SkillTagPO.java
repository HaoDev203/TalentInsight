package com.njuit.ti.governance.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** skill_tag 的持久化对象（tasks 5.1.2）。两层结构 D-18：课程锚点 + 外部映射。 */
@TableName("skill_tag")
public class SkillTagPO {

    @TableId(type = IdType.AUTO)
    public Long id;
    public String name;
    public String nameNorm;
    /** TagType.code() */
    public String tagType;
    /** TagDimension.code()：技能/工具/工程能力（单值，CK-31） */
    public String category;
    public Long mappedToId;
    public Long mapSuggestedId;
    public BigDecimal mapSuggestedScore;
    public Long mapConfirmedBy;
    public LocalDateTime mapConfirmedAt;
    /** TagCreatedSource.code() */
    public String createSource;
    @TableField("is_deleted")
    public Integer isDeleted;
}
