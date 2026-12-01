package com.njuit.ti.system.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * sys_user（账号）的持久化对象（tasks 5.1.6）。
 *
 * <p><b>为什么不把注解写进领域对象</b>：领域对象用不可变构造 + 业务强校验（如 BCrypt 只收 60 位串），
 * MyBatis 反序列化要绕过构造器；把 {@code @TableName} 贴上去等于让表结构反向侵入领域模型。
 * PO 只做「列 ↔ 字段」的搬运，枚举与日期的翻译在适配器里做。
 *
 * <p><b>字段 public 且没有 getter/setter</b>：MyBatis 通过字段反射读写；四十行样板
 * 只会把真正需要核对的映射差异（列名、枚举取值）淹掉。查询条件一律写成列名字符串。
 */
@TableName("sys_user")
public class SysUserPO {

    @TableId(type = IdType.AUTO)
    public Long id;
    /** 登录名（UK-33，已归一） */
    public String username;

    /** 姓名 */
    public String displayName;

    /** 60 位 BCrypt（CK-69） */
    public String passwordHash;

    /** 所属院系 */
    public String dept;

    /** 账户城市（MET-08【本地】依据） */
    public String city;

    /** 启用/停用（UserStatus.code） */
    public String status;

    /** 最近登录 */
    public java.time.LocalDateTime lastLoginAt;

    /** 改密时间 */
    public java.time.LocalDateTime pwdUpdatedAt;

    /** 逻辑删除（全局配置靠它） */
    @TableField("is_deleted")
    public Integer isDeleted;
}
