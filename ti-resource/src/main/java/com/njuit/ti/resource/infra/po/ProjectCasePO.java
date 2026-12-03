package com.njuit.ti.resource.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/** project_case 的持久化对象（tasks 5.1.4）。文件元信息是四列，没有 file_id（DB-CUT-10）。 */
@TableName("project_case")
public class ProjectCasePO {

    @TableId(type = IdType.AUTO)
    public Long id;
    public String name;
    /** ProjectResourceType.code() */
    public String resourceType;
    public String fileName;
    public String storagePath;
    public String contentType;
    public Long sizeBytes;
    public String industryScene;
    public Long uploadedBy;
    public LocalDateTime uploadedAt;
    @TableField("is_deleted")
    public Integer isDeleted;
}
