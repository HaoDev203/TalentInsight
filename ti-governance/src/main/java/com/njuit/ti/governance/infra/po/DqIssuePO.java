package com.njuit.ti.governance.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * dq_issue 的持久化对象（tasks 5.1.2）。
 *
 * <p><b>没有 isDeleted</b>：本表只增不改也不删（台账留痕），DDL 里没有 is_deleted 列。
 */
@TableName("dq_issue")
public class DqIssuePO {

    @TableId(type = IdType.AUTO)
    public Long id;
    public Long taskId;
    public Long ruleId;
    /** QualityIssueType.code() */
    public String issueType;
    public String targetTable;
    public Long recordId;
    public String fieldName;
    public String description;
    public String beforeValue;
    public String afterValue;
    /** IssueStatus.code() */
    public String status;
    public Long handlerId;
    public LocalDateTime handledAt;
    public String handleResult;
    public LocalDateTime detectedAt;
}
