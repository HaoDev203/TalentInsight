package com.njuit.ti.governance.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * dq_rule 的持久化对象（tasks 5.1.2）。
 *
 * <p><b>没有 isDeleted</b>：规则用 {@code is_enabled} 停用，不做逻辑删除（停用后仍要能查到历史规则名）。
 */
@TableName("dq_rule")
public class CleaningRulePO {

    @TableId(type = IdType.AUTO)
    public Long id;
    public String ruleName;
    /** RuleType.code() */
    public String ruleType;
    public String targetTable;
    public String targetField;
    public String conditionExpr;
    /** RuleAction.code() */
    public String action;
    public String replacement;
    public Integer isEnabled;
    public Long createdBy;
}
