package com.njuit.ti.resource.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/** course_update_suggestion 的持久化对象（tasks 5.1.4，REQ-25/26）。 */
@TableName("course_update_suggestion")
public class CourseUpdateSuggestionPO {

    @TableId(type = IdType.AUTO)
    public Long id;
    public Long courseId;
    public Long proposerId;
    public String content;
    public String basis;
    public Long relatedSkillTagId;
    public String relatedMetricCode;
    /** SuggestionState.code() */
    public String status;
    public Long approverId;
    public LocalDateTime approvedAt;
    public String rejectReason;
    @TableField("is_deleted")
    public Integer isDeleted;
}
