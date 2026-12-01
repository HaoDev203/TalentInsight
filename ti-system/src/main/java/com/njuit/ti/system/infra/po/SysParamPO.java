package com.njuit.ti.system.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * sys_param（系统参数）的持久化对象（tasks 5.1.6）。
 *
 * <p><b>为什么不把注解写进领域对象</b>：领域对象用不可变构造 + 业务强校验（如 BCrypt 只收 60 位串），
 * MyBatis 反序列化要绕过构造器；把 {@code @TableName} 贴上去等于让表结构反向侵入领域模型。
 * PO 只做「列 ↔ 字段」的搬运，枚举与日期的翻译在适配器里做。
 *
 * <p><b>字段 public 且没有 getter/setter</b>：MyBatis 通过字段反射读写；四十行样板
 * 只会把真正需要核对的映射差异（列名、枚举取值）淹掉。查询条件一律写成列名字符串。
 */
@TableName("sys_param")
public class SysParamPO {

    @TableId(type = IdType.AUTO)
    public Long id;
    /** 参数键（UK-38） */
    public String paramKey;

    /** NULL = 未确认，不是 0 */
    public String paramValue;

    /** 字符串/整数/小数/布尔/cron */
    public String valueType;

    /** 0=建议值 1=已确认 */
    @TableField("is_confirmed")
    public Integer isConfirmed;

    /** 来源说明 */
    public String sourceNote;

    /** 最近修改人 */
    public Long updatedBy;
}
