package com.njuit.ti.collection.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * imp_row_result（逐行导入结果）的持久化对象（tasks 5.1.1）。
 *
 * <p>字段 public 无 getter/setter：MyBatis 走字段反射，查询条件一律写列名字符串，
 * 省下来的样板比它挡住的错误多。
 *
 * <p><b>刻意不含的列</b>：created_at（同上）
 * 领域对象没有对应概念，写进 PO 只会让人以为它们参与业务。
 */
@TableName("imp_row_result")
public class ImpRowResultPO {

    @TableId(type = IdType.AUTO)
    public Long id;
    /** FK-28 → imp_task.id */
    public Long taskId;

    /** 文件内行号，从 1 起（UK-20） */
    public Integer rowNo;

    /** RowResult.code() */
    public String result;

    /** 如 SOURCE_MISSING */
    public String errorCode;

    /** 缺失字段名 */
    public String errorField;

    /** 人可读原因 */
    public String errorMessage;

    /** 成功时指向入库的发布帖（FK-29） */
    public Long postId;

    /** 导入期打标命中的标签名，逗号分隔（v0.28 / V13）；NULL＝未命中或未打标 */
    public String tagNames;

    /** 打标失败原因（v0.28 / V13）；非空＝未打标，不是「无标签」 */
    public String tagError;
}
