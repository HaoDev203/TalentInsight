package com.njuit.ti.governance.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.njuit.ti.governance.infra.po.JobPostPO;
import com.njuit.ti.governance.infra.po.PostSkillNamePO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

/**
 * {@code job_post} 的 Mapper（tasks 5.1.2）。
 *
 * <p><b>只读</b>：治理侧对 job_post 只有 SELECT 授权（V2 的 B-2 段），写会撞 1142。
 *
 * <p>两条 join 查询分别服务 AI 判定取样与赛道判定取样：两者都要「按岗位/按企业取最近的 JD」，
 * 而 job_post 上没有 std_position_id 与 enterprise_id（归属在 job_title 上，db-design §6.3 取舍 1），
 * 所以必须 join，不能靠单表条件凑。
 */
@Mapper
public interface JobPostLookupMapper extends BaseMapper<JobPostPO> {

    /** 某标准岗位下最近的 JD 正文（T-03 AI 协同判定的取样输入）。 */
    @Select("SELECT p.jd_text FROM job_post p "
            + "JOIN job_title jt ON jt.id = p.job_title_id "
            + "WHERE jt.std_position_id = #{positionId} AND p.is_deleted = 0 AND jt.is_deleted = 0 "
            + "AND p.jd_text IS NOT NULL AND p.jd_text <> '' "
            + "ORDER BY p.collect_time DESC LIMIT #{limit}")
    List<String> recentJdTextsByPosition(@Param("positionId") long positionId, @Param("limit") int limit);

    /** 某企业最近的发布帖（只取标题，正文不参与赛道判定）。 */
    @Select("SELECT p.* FROM job_post p "
            + "JOIN job_title jt ON jt.id = p.job_title_id "
            + "WHERE jt.enterprise_id = #{enterpriseId} AND p.is_deleted = 0 AND jt.is_deleted = 0 "
            + "ORDER BY p.collect_time DESC LIMIT #{limit}")
    List<JobPostPO> recentPostsByEnterprise(@Param("enterpriseId") long enterpriseId, @Param("limit") int limit);

    /** 一批帖子已抽取到的技能标签名（企业 JD 特征的第二段）。 */
    @Select("<script>SELECT pst.post_id AS postId, st.name AS tagName FROM post_skill_tag pst "
            + "JOIN skill_tag st ON st.id = pst.skill_tag_id AND st.is_deleted = 0 "
            + "WHERE pst.post_id IN "
            + "<foreach item='id' collection='postIds' open='(' separator=',' close=')'>#{id}</foreach>"
            + "</script>")
    List<PostSkillNamePO> tagNamesByPosts(@Param("postIds") Collection<Long> postIds);
}
