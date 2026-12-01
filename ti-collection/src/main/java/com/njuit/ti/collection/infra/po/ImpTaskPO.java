package com.njuit.ti.collection.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * imp_task（导入任务）的持久化对象（tasks 5.1.1）。
 *
 * <p>字段 public 无 getter/setter：MyBatis 走字段反射，查询条件一律写列名字符串，
 * 省下来的样板比它挡住的错误多。
 *
 * <p><b>刻意不含的列</b>：created_at / updated_at（DB 默认值与 ON UPDATE 负责）
 * 领域对象没有对应概念，写进 PO 只会让人以为它们参与业务。
 */
@TableName("imp_task")
public class ImpTaskPO {

    @TableId(type = IdType.AUTO)
    public Long id;
    /** 业务单号（UK-19） */
    public String taskNo;

    /** TaskType.code() */
    public String taskType;

    /** SourceChannel.code() */
    public String sourceChannel;

    /** 原始文件名；手工补录为空 */
    public String fileName;

    /** 存储相对路径；与 file_name 成对 */
    public String storagePath;

    /** ImportTaskState.code()（列名是 status 不是 state） */
    public String status;

    /** 解析出的总行数；NULL = 未知 */
    public Integer totalRows;

    /** 成功行数（AC-01） */
    public Integer successRows;

    /** 失败行数（AC-01） */
    public Integer failedRows;

    /** 整批失败原因 */
    public String errorSummary;

    /** 开始时刻 */
    public java.time.LocalDateTime startedAt;

    /** 结束时刻 */
    public java.time.LocalDateTime finishedAt;

    /** 发起人（FK-27） */
    public Long createdBy;

    /** 逻辑删除（全局配置按属性名找它，故必须叫 isDeleted） */
    @TableField("is_deleted")
    public Integer isDeleted;
}
