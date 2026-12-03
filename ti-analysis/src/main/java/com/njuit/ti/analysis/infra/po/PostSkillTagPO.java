package com.njuit.ti.analysis.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/** post_skill_tag（V1 A-7）。逻辑删除字段名必须是 isDeleted（MP 按属性名查找）。 */
@TableName("post_skill_tag")
public class PostSkillTagPO {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long postId;
    public Long skillTagId;
    public Integer mentionCount;
    public String evidenceText;
    public String extractSource;
    public Long correctedBy;
    public LocalDateTime correctedAt;
    public LocalDateTime createdAt;
    @TableField("is_deleted")
    public Integer isDeleted;
}
