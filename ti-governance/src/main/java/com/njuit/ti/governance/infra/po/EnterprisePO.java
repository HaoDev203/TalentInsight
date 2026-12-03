package com.njuit.ti.governance.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/** ent_enterprise 的持久化对象（tasks 5.1.2）。track / is_internal 是三态 NULL 列，见 db-design §8.3。 */
@TableName("ent_enterprise")
public class EnterprisePO {

    @TableId(type = IdType.AUTO)
    public Long id;
    public String name;
    public String nameNorm;
    public String creditCode;
    /** Province.code() */
    public String province;
    public String city;
    /** Track.code()；NULL = 未判定 */
    public String track;
    /** 1=校内 / 0=校外 / NULL=未判定 */
    public Integer isInternal;
    public LocalDateTime firstSeenAt;
    /** SourceChannel.code() */
    public String sourceChannel;
    @TableField("is_deleted")
    public Integer isDeleted;
}
