package com.njuit.ti.resource.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** case_kp 的持久化对象（tasks 5.1.4）。纯关联表，无逻辑删除列。 */
@TableName("case_kp")
public class CaseKpPO {

    @TableId(type = IdType.AUTO)
    public Long id;
    public Long caseId;
    public Long knowledgePointId;
}
