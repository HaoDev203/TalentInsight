package com.njuit.ti.analysis.infra.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 分析域只读聚合（tasks 5.1.3）。
 *
 * <p>只查 ti_analysis 有权限的对象：三个 V2 视图、V3 的课程覆盖视图、
 * 以及自有表 skill_tag / std_position / post_skill_tag / mth_demand。
 * 城市、赛道、薪资、学历、经验等列不在授权视图里（在 ent_enterprise / job_post 表上，
 * 本账号无 SELECT），因此本接口不提供这些口径——对应 MetricQueryRepository 里显式降级的方法。
 */
@Mapper
public interface AnalysisQueryMapper {

    @Select("SELECT COUNT(*) FROM v_post_for_analysis "
            + "WHERE stat_month >= #{from} AND stat_month <= #{to}")
    long countPosts(@Param("from") String from, @Param("to") String to);

    @Select("SELECT COUNT(*) FROM v_post_for_analysis WHERE DATE(original_publish_time) = #{day}")
    long countPostsOnDay(@Param("day") String day);

    @Select("SELECT "
            + "COALESCE(SUM(CASE WHEN is_ai_related = 1 THEN 1 ELSE 0 END), 0) AS ai, "
            + "COALESCE(SUM(CASE WHEN is_ai_related IN (0,1) THEN 1 ELSE 0 END), 0) AS judged, "
            + "COALESCE(SUM(CASE WHEN is_ai_related IS NULL THEN 1 ELSE 0 END), 0) AS undetermined "
            + "FROM v_post_for_analysis WHERE stat_month >= #{from} AND stat_month <= #{to}")
    Map<String, Object> aiCounts(@Param("from") String from, @Param("to") String to);

    @Select("SELECT COUNT(*) FROM skill_tag WHERE is_deleted = 0 "
            + "AND created_at >= #{from} AND created_at < #{to}")
    long countSkillTags(@Param("from") String from, @Param("to") String to);

    /**
     * 未映射标签数（BI-10 的「需求有、课程无」）。
     *
     * <p>必须限定 {@code tag_type='外部技能标签'}：课程标签的 {@code mapped_to_id} 天然为 NULL
     * （它是映射的<em>目标</em>，不指向任何标签），漏掉这个条件会把全部课程标签算成「未映射」，
     * 紧缺数凭空多出十几条。同文件的 {@link #unmappedTags()} 一直是带这个条件的，
     * 两处口径必须一致，否则「有多少个未映射」会出现两个答案。
     */
    @Select("SELECT COUNT(*) FROM skill_tag WHERE is_deleted = 0 AND mapped_to_id IS NULL "
            + "AND tag_type = '外部技能标签'")
    long countUnmappedTags();

    @Select("SELECT COUNT(*) FROM skill_tag WHERE id = #{tagId} AND is_deleted = 0")
    long countTagById(@Param("tagId") long tagId);

    /** 首抽：未抽取且 retry_count=0；与补抽行集不相交（tasks 5.7.3）。 */
    @Select("SELECT id, jd_text, skill_extract_state, extract_retry_count, extract_next_retry_at "
            + "FROM v_post_pending_extract "
            + "WHERE skill_extract_state = '未抽取' AND extract_retry_count = 0 "
            + "ORDER BY id LIMIT #{limit}")
    List<Map<String, Object>> nextExtractBatch(@Param("limit") int limit);

    /** 补抽：已失败 1~4 次且到期；第 5 次转人工，不再捞。 */
    @Select("SELECT id, jd_text, skill_extract_state, extract_retry_count, extract_next_retry_at "
            + "FROM v_post_pending_extract "
            + "WHERE extract_retry_count BETWEEN 1 AND 4 AND extract_next_retry_at <= #{now} "
            + "ORDER BY extract_next_retry_at ASC LIMIT #{limit}")
    List<Map<String, Object>> dueExtractBatch(@Param("limit") int limit,
                                             @Param("now") java.time.LocalDateTime now);

    /** 5.6.2 开发默认检索：只查授权视图，用 LIKE 降级，不直接访问 job_post。 */
    @Select("SELECT job_title_id FROM v_title_for_analysis "
            + "WHERE raw_name LIKE CONCAT('%', #{keyword}, '%') "
            + "OR std_position_name LIKE CONCAT('%', #{keyword}, '%') "
            + "GROUP BY job_title_id LIMIT #{limit}")
    List<Map<String, Object>> searchTitles(@Param("keyword") String keyword, @Param("limit") int limit);

    @Select("SELECT course_id, course_name, skill_tag_id, skill_tag_name "
            + "FROM v_course_skill_coverage")
    List<Map<String, Object>> courseCoverage();

    @Select("SELECT enterprise_id, std_position_id, SUM(headcount) AS headcount, "
            + "COUNT(*) AS post_count FROM v_post_for_analysis WHERE stat_month = #{month} "
            + "GROUP BY enterprise_id, std_position_id")
    List<Map<String, Object>> monthlyDemand(@Param("month") String month);

    @Select("SELECT b.skill_tag_id AS tag_id, st.name AS tag_name, "
            + "COUNT(DISTINCT a.post_id) AS co_count "
            + "FROM post_skill_tag a "
            + "JOIN post_skill_tag b ON b.post_id = a.post_id "
            + "  AND b.skill_tag_id <> a.skill_tag_id AND b.is_deleted = 0 "
            + "JOIN skill_tag st ON st.id = b.skill_tag_id AND st.is_deleted = 0 "
            + "WHERE a.skill_tag_id = #{tagId} AND a.is_deleted = 0 "
            + "GROUP BY b.skill_tag_id, st.name ORDER BY co_count DESC LIMIT #{topN}")
    List<Map<String, Object>> cooccurrence(@Param("tagId") long tagId, @Param("topN") int topN);

    @Select("SELECT COUNT(DISTINCT post_id) FROM post_skill_tag "
            + "WHERE skill_tag_id = #{tagId} AND is_deleted = 0")
    long postsWithTag(@Param("tagId") long tagId);

    @Select("SELECT id, name FROM skill_tag WHERE is_deleted = 0 "
            + "AND tag_type = '外部技能标签' AND mapped_to_id IS NULL ORDER BY id")
    List<Map<String, Object>> unmappedTags();

    @Select("SELECT COUNT(*) FROM skill_tag WHERE is_deleted = 0 AND tag_type = '课程技能标签'")
    long countCourseTags();
}
