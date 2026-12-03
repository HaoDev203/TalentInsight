package com.njuit.ti.governance.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * job_title 的持久化对象（tasks 5.1.2）。
 *
 * <p>{@code raw_name} 入库后不可改写（附录 B.3「原样保留」）：本 PO 参与 UPDATE，
 * 但 {@code JobTitleRepositoryImpl.confirmNormalization} 只写归一三列 + 建议两列，
 * 从不把 rawName 放进 update 语句。
 */
@TableName("job_title")
public class JobTitlePO {

    @TableId(type = IdType.AUTO)
    public Long id;
    public String rawName;
    public Long enterpriseId;
    /** NULL = 未归一（BI-04） */
    public Long stdPositionId;
    /** NormalizeMode.code()；与 normalizedBy / normalizedAt 同空同非空（ck_jt_13） */
    public String normalizeMode;
    public Long normalizedBy;
    public LocalDateTime normalizedAt;
    public Long suggestionPositionId;
    public String suggestionReason;
    @TableField("is_deleted")
    public Integer isDeleted;
}
