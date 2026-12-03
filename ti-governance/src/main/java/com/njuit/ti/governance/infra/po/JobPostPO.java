package com.njuit.ti.governance.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * job_post 的只读投影（tasks 5.1.2，P-43）。
 *
 * <p>治理侧对 {@code job_post} 只有 SELECT 权限（V2 的 B-2 段），
 * 本 PO 只用于 {@code JobPostQuery} 与 JD 取样，不参与任何写入。
 */
@TableName("job_post")
public class JobPostPO {

    @TableId(type = IdType.AUTO)
    public Long id;
    public Long jobTitleId;
    /** SourceChannel.code() */
    public String sourceChannel;
    public String sourceUrl;
    public String externalNo;
    public LocalDateTime originalPublishTime;
    public LocalDateTime collectTime;
    public String enterpriseNameRaw;
    public String titleNameRaw;
    public String workCity;
    public Integer headcount;
    public Integer salaryMin;
    public Integer salaryMax;
    /** EducationLevel.code()；缺失记「未标注」 */
    public String education;
    /** ExperienceLevel.code() */
    public String experience;
    public String jdText;
    public Integer snapshotVersion;
    @TableField("is_deleted")
    public Integer isDeleted;
}
