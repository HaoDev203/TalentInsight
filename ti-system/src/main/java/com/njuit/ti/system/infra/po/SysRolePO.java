package com.njuit.ti.system.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * sys_role（角色）的持久化对象（tasks 5.1.6）。
 *
 * <p><b>为什么不把注解写进领域对象</b>：领域对象用不可变构造 + 业务强校验（如 BCrypt 只收 60 位串），
 * MyBatis 反序列化要绕过构造器；把 {@code @TableName} 贴上去等于让表结构反向侵入领域模型。
 * PO 只做「列 ↔ 字段」的搬运，枚举与日期的翻译在适配器里做。
 *
 * <p><b>字段 public 且没有 getter/setter</b>：MyBatis 通过字段反射读写；四十行样板
 * 只会把真正需要核对的映射差异（列名、枚举取值）淹掉。查询条件一律写成列名字符串。
 */
@TableName("sys_role")
public class SysRolePO {

    @TableId(type = IdType.AUTO)
    public Long id;
    /** RoleCode.name()（英文） */
    public String code;

    /** RoleCode.displayName() */
    public String name;

    /** RoleClass.code() */
    public String roleClass;

    /** DataScope.code() */
    public String dataScope;
}
