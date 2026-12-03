package com.njuit.ti.resource.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;

/**
 * course 的持久化对象（tasks 5.1.4）。
 *
 * <p>字段 public 无 getter/setter：MyBatis 走字段反射，条件一律写列名字符串。
 * 审计列（created_at / updated_at）不进 PO——领域对象没有对应概念，
 * 交给数据库默认值与 ON UPDATE 维护。
 */
@TableName("course")
public class CoursePO {

    @TableId(type = IdType.AUTO)
    public Long id;
    public String name;
    public String major;
    public BigDecimal credit;
    public Integer hours;
    /** CourseStatus.code() */
    public String status;
    /** 逻辑删除：属性名必须是 isDeleted（全局 logic-delete-field 按属性名匹配） */
    @TableField("is_deleted")
    public Integer isDeleted;
}
