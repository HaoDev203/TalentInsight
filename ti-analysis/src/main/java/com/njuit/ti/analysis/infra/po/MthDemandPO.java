package com.njuit.ti.analysis.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/** mth_demand（V1 A-5）。本表无 is_deleted 列，故 PO 不声明逻辑删除属性。 */
@TableName("mth_demand")
public class MthDemandPO {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long enterpriseId;
    public Long stdPositionId;
    /** CHAR(7) 'YYYY-MM'，与 MonthPeriod.text() 同形。 */
    public String statMonth;
    /** NULL 当且仅当 headcountState='不可计算'（ck_mth_22）。 */
    public Integer headcount;
    public String headcountState;
    public Integer validPostCount;
    public String validityState;
    public String calcBatchNo;
    public LocalDateTime computedAt;
}
