package com.njuit.ti.governance.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.njuit.ti.governance.infra.po.DqIssuePO;
import com.njuit.ti.governance.infra.po.TagPostCountPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

/**
 * {@code dq_issue} 的 Mapper（tasks 5.1.2）。
 *
 * <p>台账只增不改：除 {@code updateById}（写处理人 / 结论）外不提供任何删除方法。
 *
 * <p>下面几条聚合 SQL 手写在注解里而不是用 {@code QueryWrapper}：
 * {@code COUNT(DISTINCT ...)} 与 {@code GROUP BY} 用 Wrapper 拼出来既读不懂也测不了，
 * 而 plan 3.8 对统计 SQL 的要求就是「手写、可评审」。
 */
@Mapper
public interface DqIssueMapper extends BaseMapper<DqIssuePO> {

    /**
     * 参与质检的记录数（评分分母）。
     *
     * <p>取自 {@code imp_row_result}：导入批次逐行留痕，行数就是这一批被质检的记录数。
     * 治理侧对该表的 SELECT 授权见 {@code V5__governance_read_grants.sql}
     * （V2 只授了 job_post / post_skill_tag，属 Phase 5 补授）。
     */
    @Select("SELECT COUNT(*) FROM imp_row_result WHERE task_id = #{taskId}")
    long countInspectedRecords(@Param("taskId") long taskId);

    /**
     * 某类问题命中的**去重记录数**（评分分子）。
     *
     * <p>按记录去重而不是按问题条数：同一记录缺 3 个字段只算 1 条问题记录，
     * 否则字段多的记录会被系统性放大成低分（tasks 2.4.16 已定口径）。
     */
    @Select("SELECT COUNT(DISTINCT record_id) FROM dq_issue "
            + "WHERE task_id = #{taskId} AND issue_type = #{issueType} AND record_id IS NOT NULL")
    long countDistinctRecords(@Param("taskId") long taskId, @Param("issueType") String issueType);

    /** 规则命中数 = 该规则下的问题行数（原 {@code dq_rule_run} 的职责，db-design §6.3 ix_issue_rule）。 */
    @Select("SELECT COUNT(*) FROM dq_issue WHERE rule_id = #{ruleId}")
    long countByRule(@Param("ruleId") long ruleId);

    /** 标签→帖数（MET-02 频次、映射待办），由标签侧反向进入 {@code ix_pst_tag}。 */
    @Select("<script>SELECT skill_tag_id AS skillTagId, COUNT(*) AS postCount FROM post_skill_tag "
            + "WHERE skill_tag_id IN "
            + "<foreach item='id' collection='tagIds' open='(' separator=',' close=')'>#{id}</foreach> "
            + "GROUP BY skill_tag_id</script>")
    List<TagPostCountPO> countPostsByTag(@Param("tagIds") Collection<Long> tagIds);
}
