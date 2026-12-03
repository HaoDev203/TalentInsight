package com.njuit.ti.governance.infra.po;

/**
 * 「某标签被多少个发布帖引用」的聚合投影（tasks 5.1.2）。
 *
 * <p>只服务 {@code SkillTagRepository.countPosts}：MET-02 的频次与标签映射待办都要这个数。
 * 单独一个两字段的类，是为了让 MyBatis 按列名直接填充，不必为一行统计结果写 resultMap。
 */
public class TagPostCountPO {

    public Long skillTagId;
    public Integer postCount;
}
