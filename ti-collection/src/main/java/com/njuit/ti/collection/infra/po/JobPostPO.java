package com.njuit.ti.collection.infra.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * job_post（招聘发布帖）的持久化对象（tasks 5.1.1）。
 *
 * <p>字段 public 无 getter/setter：MyBatis 走字段反射，查询条件一律写列名字符串，
 * 省下来的样板比它挡住的错误多。
 *
 * <p><b>刻意不含的列</b>：`stat_month`（**生成列，插入会报错**）、`url_hash`（BINARY(32)，由唯一索引口径承担）、created_at / updated_at、is_deleted 之外的审计列
 * 领域对象没有对应概念，写进 PO 只会让人以为它们参与业务。
 */
@TableName("job_post")
public class JobPostPO {

    @TableId(type = IdType.AUTO)
    public Long id;
    /** FK-06 → job_title.id */
    public Long jobTitleId;

    /** SourceChannel.code() */
    public String sourceChannel;

    /** 原始链接（DC-01 二选一） */
    public String sourceUrl;

    /**
     * {@code SHA-256(source_url)} 的原始 32 字节（tasks 5.1.1）。
     *
     * <p>必须写：唯一键是 {@code uk_post_url(source_channel, url_hash)}，而 MySQL 的唯一索引
     * **不约束 NULL**——不填这一列，重复导入会照样入库，判重等于没有。
     */
    public byte[] urlHash;

    /** 外部记录号（DC-01 二选一） */
    public String externalNo;

    /** 有效期与月度归属基准 */
    public java.time.LocalDateTime originalPublishTime;

    /** 采集时间 */
    public java.time.LocalDateTime collectTime;

    /** 企业名称原文 */
    public String enterpriseNameRaw;

    /** 职位名称原文 */
    public String titleNameRaw;

    /** 工作城市 */
    public String workCity;

    /** NULL = 未标注，不得填 0 */
    public Integer headcount;

    /** 元/月；与 salary_max 同空同非空 */
    public Integer salaryMin;

    /** 元/月 */
    public Integer salaryMax;

    /** EducationLevel.code()；缺失记「未标注」 */
    public String education;

    /** ExperienceLevel.code()；缺失记「未标注」 */
    public String experience;

    /** 技能抽取唯一输入 */
    public String jdText;

    /** SkillExtractState.code() */
    public String skillExtractState;

    /** 最近一次抽取完成时间 */
    public java.time.LocalDateTime extractAt;

    /** 补抽次数 ≤5 */
    public Integer extractRetryCount;

    /** 下次补抽时间 */
    public java.time.LocalDateTime extractNextRetryAt;

    /** 每采集一次 +1 */
    public Integer snapshotVersion;

    /** 逻辑删除（全局配置按属性名找它，故必须叫 isDeleted） */
    @TableField("is_deleted")
    public Integer isDeleted;
}
