package com.njuit.ti.system.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * sys_approval（复核申请）的持久化对象（tasks 5.1.6）。
 *
 * <p><b>为什么不把注解写进领域对象</b>：领域对象用不可变构造 + 业务强校验（如 BCrypt 只收 60 位串），
 * MyBatis 反序列化要绕过构造器；把 {@code @TableName} 贴上去等于让表结构反向侵入领域模型。
 * PO 只做「列 ↔ 字段」的搬运，枚举与日期的翻译在适配器里做。
 *
 * <p><b>字段 public 且没有 getter/setter</b>：MyBatis 通过字段反射读写；四十行样板
 * 只会把真正需要核对的映射差异（列名、枚举取值）淹掉。查询条件一律写成列名字符串。
 */
@TableName("sys_approval")
public class SysApprovalPO {

    @TableId(type = IdType.AUTO)
    public Long id;
    /** ApprovalBizType.code() */
    public String bizType;

    /** 目标对象标识 */
    public String bizId;

    /** 申请内容快照（CK-75） */
    public String payloadJson;

    /** 申请人（第一人） */
    public Long applicantId;

    /** 复核人（第二人，≠ 申请人） */
    public Long approverId;

    /** ReviewState.code() */
    public String status;

    /** 申请时间 */
    public java.time.LocalDateTime appliedAt;

    /** 复核时间 */
    public java.time.LocalDateTime approvedAt;
}
