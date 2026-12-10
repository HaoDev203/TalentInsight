package com.njuit.ti.analysis.infra.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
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

    /**
     * 按「企业 / 岗位 / 技能」过滤后统计帖子数（REQ-10、AC-13；tasks 5.1.3 P-84）。
     *
     * <p><b>没有区域条件</b>：`v_post_for_analysis` 未暴露 `work_city / province`，
     * 城市列在 `job_post` / `ent_enterprise` 上，`ti_analysis` 无 SELECT。与其在 SQL 里
     * 假装过滤、实际忽略（用户筛了江苏却看到全国），不如让区域这一维不存在——
     * 筛选栏已同步去掉，见 tasks P-84。
     *
     * <p>`#{x,jdbcType=BIGINT} IS NULL` 是「可选条件」的写法：未传时整体短路成
     * `NULL IS NULL`，传值时退化为等值比较。**必须带 jdbcType**，否则 MySQL 驱动在
     * null 上无法推断类型会抛 `TypeException`。
     */
    @Select("SELECT COUNT(*) FROM v_post_for_analysis v "
            + "WHERE v.stat_month >= #{from} AND v.stat_month <= #{to} "
            + "AND (#{enterpriseId,jdbcType=BIGINT} IS NULL OR v.enterprise_id = #{enterpriseId,jdbcType=BIGINT}) "
            + "AND (#{stdPositionId,jdbcType=BIGINT} IS NULL OR v.std_position_id = #{stdPositionId,jdbcType=BIGINT}) "
            + "AND (#{skillTagId,jdbcType=BIGINT} IS NULL OR EXISTS ("
            + "  SELECT 1 FROM post_skill_tag pst WHERE pst.post_id = v.post_id "
            + "  AND pst.skill_tag_id = #{skillTagId,jdbcType=BIGINT} AND pst.is_deleted = 0))")
    long countPostsFiltered(@Param("from") String from, @Param("to") String to,
                            @Param("enterpriseId") Long enterpriseId,
                            @Param("stdPositionId") Long stdPositionId,
                            @Param("skillTagId") Long skillTagId);

    /**
     * 岗位需求排行（MET-09、AC-52；tasks 5.1.3 P-84）。
     *
     * <p>需求量取 `COUNT(*)` 而非 `SUM(headcount)`：`job_post.headcount` 当前 252 行全为
     * NULL（实测 2026-12-04），求和恒为 NULL，会把整列算成「不可计算」。帖子数口径与
     * MET-01 的 252 一致，两处才不会互相打脸（BI-11）。
     *
     * <p>`JOIN std_position` 是内连接，未归一（`std_position_id IS NULL`）的帖子自动落选——
     * 它们进不了岗位维度，这是 BI-04 的要求，不是漏算；差额要在页面上明说。
     */
    @Select("SELECT sp.name AS position_name, COUNT(*) AS demand_count "
            + "FROM v_post_for_analysis v "
            + "JOIN std_position sp ON sp.id = v.std_position_id AND sp.is_deleted = 0 "
            + "WHERE v.stat_month >= #{from} AND v.stat_month <= #{to} "
            + "AND (#{enterpriseId,jdbcType=BIGINT} IS NULL OR v.enterprise_id = #{enterpriseId,jdbcType=BIGINT}) "
            + "AND (#{stdPositionId,jdbcType=BIGINT} IS NULL OR v.std_position_id = #{stdPositionId,jdbcType=BIGINT}) "
            + "AND (#{skillTagId,jdbcType=BIGINT} IS NULL OR EXISTS ("
            + "  SELECT 1 FROM post_skill_tag pst WHERE pst.post_id = v.post_id "
            + "  AND pst.skill_tag_id = #{skillTagId,jdbcType=BIGINT} AND pst.is_deleted = 0)) "
            + "GROUP BY sp.id, sp.name ORDER BY demand_count DESC, sp.name ASC LIMIT #{limit}")
    List<Map<String, Object>> positionDemand(@Param("from") String from, @Param("to") String to,
                                             @Param("enterpriseId") Long enterpriseId,
                                             @Param("stdPositionId") Long stdPositionId,
                                             @Param("skillTagId") Long skillTagId,
                                             @Param("limit") int limit);

    /**
     * 每岗位的覆盖城市（MET-09 明细的「覆盖城市」列；spec v3.17、plan v0.66）。
     *
     * <p><b>为什么从区域视图取而不是给 {@code v_post_for_analysis} 加列</b>：`V16` 已把
     * `work_city` 放在 `v_post_region_for_analysis` 里并授了 `ti_analysis`，取它不产生任何新授权；
     * 给分析视图加列则会同时扩权给所有持有它的账号（db-design §6.4）。
     *
     * <p><b>四个筛选维度与 {@link #positionDemand} 同源</b>（企业 / 岗位 / 技能 / 时间），
     * 且都用 `COUNT(DISTINCT post_id)`：否则明细的「覆盖城市」会与 MET-08 的城市分布
     * 用两套口径，同屏两个分母（BI-11）。
     *
     * <p>排序放在 SQL（岗位内按该城市帖数降序），Java 侧再按岗位聚合截断——一次扫完，
     * 不为 topN 个岗位各发一次查询。
     */
    @Select("SELECT sp.name AS position_name, r.work_city AS work_city, "
            + "COUNT(DISTINCT r.post_id) AS post_count "
            + "FROM v_post_region_for_analysis r "
            + "JOIN std_position sp ON sp.id = r.std_position_id AND sp.is_deleted = 0 "
            + "WHERE r.stat_month >= #{from} AND r.stat_month <= #{to} "
            + "AND (#{enterpriseId,jdbcType=BIGINT} IS NULL OR r.enterprise_id = #{enterpriseId,jdbcType=BIGINT}) "
            + "AND (#{stdPositionId,jdbcType=BIGINT} IS NULL OR r.std_position_id = #{stdPositionId,jdbcType=BIGINT}) "
            + "AND (#{skillTagId,jdbcType=BIGINT} IS NULL OR EXISTS ("
            + "  SELECT 1 FROM post_skill_tag pst WHERE pst.post_id = r.post_id "
            + "  AND pst.skill_tag_id = #{skillTagId,jdbcType=BIGINT} AND pst.is_deleted = 0)) "
            + "GROUP BY sp.id, sp.name, r.work_city ORDER BY sp.name, post_count DESC")
    List<Map<String, Object>> positionCities(@Param("from") String from, @Param("to") String to,
                                             @Param("enterpriseId") Long enterpriseId,
                                             @Param("stdPositionId") Long stdPositionId,
                                             @Param("skillTagId") Long skillTagId);

    /**
     * 岗位的核心技能（取前若干个，排序在 Java 侧按频次做）。
     *
     * <p>一次取全部岗位再分组，而不是「每个岗位查一次」——排行 topN 若为 20 就是 20 次往返，
     * 而总量只有百级帖子，一次扫完更省。哪个岗位取几个由调用方决定，SQL 只负责计数。
     */
    @Select("SELECT sp.name AS position_name, st.name AS skill_name, "
            + "COUNT(DISTINCT v.post_id) AS used "
            + "FROM v_post_for_analysis v "
            + "JOIN std_position sp ON sp.id = v.std_position_id AND sp.is_deleted = 0 "
            + "JOIN post_skill_tag pst ON pst.post_id = v.post_id AND pst.is_deleted = 0 "
            + "JOIN skill_tag st ON st.id = pst.skill_tag_id AND st.is_deleted = 0 "
            + "WHERE v.stat_month >= #{from} AND v.stat_month <= #{to} "
            + "AND (#{enterpriseId,jdbcType=BIGINT} IS NULL OR v.enterprise_id = #{enterpriseId,jdbcType=BIGINT}) "
            + "AND (#{stdPositionId,jdbcType=BIGINT} IS NULL OR v.std_position_id = #{stdPositionId,jdbcType=BIGINT}) "
            + "AND (#{skillTagId,jdbcType=BIGINT} IS NULL OR EXISTS ("
            + "  SELECT 1 FROM post_skill_tag x WHERE x.post_id = v.post_id "
            + "  AND x.skill_tag_id = #{skillTagId,jdbcType=BIGINT} AND x.is_deleted = 0)) "
            + "GROUP BY sp.id, sp.name, st.id, st.name ORDER BY sp.name ASC, used DESC")
    List<Map<String, Object>> positionSkills(@Param("from") String from, @Param("to") String to,
                                             @Param("enterpriseId") Long enterpriseId,
                                             @Param("stdPositionId") Long stdPositionId,
                                             @Param("skillTagId") Long skillTagId);

    @Select("SELECT COUNT(*) FROM v_post_for_analysis WHERE DATE(original_publish_time) = #{day}")
    long countPostsOnDay(@Param("day") String day);

    /**
     * MET-03 的 AI 标记三档计数（tasks 4.4.24；plan v0.68 ② 的同一次修正）。
     *
     * <p>三个可选条件与 {@link #countPostsFiltered} 逐字对齐：原先只按 `stat_month` 过滤，
     * 看板选了企业后这张卡仍是全库的 7.38%——**画面看着正常，数字却与筛选无关**，
     * 是 BI-12 要防的「假装筛过了」。
     */
    @Select("SELECT "
            + "COALESCE(SUM(CASE WHEN is_ai_related = 1 THEN 1 ELSE 0 END), 0) AS ai, "
            + "COALESCE(SUM(CASE WHEN is_ai_related IN (0,1) THEN 1 ELSE 0 END), 0) AS judged, "
            + "COALESCE(SUM(CASE WHEN is_ai_related IS NULL THEN 1 ELSE 0 END), 0) AS undetermined "
            + "FROM v_post_for_analysis v WHERE v.stat_month >= #{from} AND v.stat_month <= #{to} "
            + "AND (#{enterpriseId,jdbcType=BIGINT} IS NULL OR v.enterprise_id = #{enterpriseId,jdbcType=BIGINT}) "
            + "AND (#{stdPositionId,jdbcType=BIGINT} IS NULL OR v.std_position_id = #{stdPositionId,jdbcType=BIGINT}) "
            + "AND (#{skillTagId,jdbcType=BIGINT} IS NULL OR EXISTS ("
            + "  SELECT 1 FROM post_skill_tag pst WHERE pst.post_id = v.post_id "
            + "  AND pst.skill_tag_id = #{skillTagId,jdbcType=BIGINT} AND pst.is_deleted = 0))")
    Map<String, Object> aiCounts(@Param("from") String from, @Param("to") String to,
                                 @Param("enterpriseId") Long enterpriseId,
                                 @Param("stdPositionId") Long stdPositionId,
                                 @Param("skillTagId") Long skillTagId);

    // -------------------------------------------------------------------------
    // 三张指标数据源视图（V16 / db-design v0.33）。此前 MET-04 / MET-08 / MET-10 不可算，
    // 缺的就是这三条通道——算法在 MetricCalculator 里早有用例，不必重写。
    // -------------------------------------------------------------------------

    /**
     * MET-04 企业主体数：本期累计 / 上期累计（REQ-40、AC-57）。
     *
     * <p><b>两个数都是「累计到期末」，不是「期内新增」</b>：AC-57 的验收原文是「显示总数
     * 28416、季度新增 416」，新增量由 {@code MetricCalculator.calcEnterpriseCount} 相减得出。
     * 若这里直接返「期内入库家数」，看板上的主数值会变成 416 而不是 28416——数字变小、
     * 看着也不像「企业主体数量」。
     *
     * <p><b>用 {@code first_seen_at} 而不是 {@code created_at}</b>：前者是「首次入库时间」
     * （附录 B.1、MET-04 的基准列），重复导入不会把它推到本期；用 {@code created_at}
     * 会把「老企业重新导入一次」算成季度新增。
     *
     * <p>区间写法是左闭右开：{@code first_seen_at < 本期末+1天} / {@code < 本期首日}。
     * 用 {@code <= 期末} 会在月末当天 23:59:59.999 这类毫秒值上漏行。
     */
    @Select("SELECT "
            + "COALESCE(SUM(CASE WHEN e.first_seen_at < #{endExclusive} THEN 1 ELSE 0 END), 0) AS current_total, "
            + "COALESCE(SUM(CASE WHEN e.first_seen_at < #{prevEndExclusive} THEN 1 ELSE 0 END), 0) AS previous_total "
            + "FROM v_enterprise_for_analysis e "
            + "WHERE (#{province,jdbcType=VARCHAR} IS NULL "
            + "  OR e.province = #{province,jdbcType=VARCHAR})")
    Map<String, Object> enterpriseCounts(@Param("endExclusive") String endExclusive,
                                         @Param("prevEndExclusive") String prevEndExclusive,
                                         @Param("province") String province);

    /**
     * MET-08 各城市岗位数（REQ-44、AC-51；极差与倍数由 {@code MetricCalculator} 算）。
     *
     * <p>四个可选条件与 {@link #countPostsFiltered} 逐字对齐（企业 / 岗位 / 技能 / 省）——
     * 少一个条件，区域对比的「各市之和」就会与 MET-01 的总量对不上，而页面上两个数
     * 都看着正常（BI-11 要防的正是这种「同一屏两个分母」）。
     *
     * <p>城市取 {@code work_city}（岗位所在市，B.4），不取企业注册市：企业在外地招人时
     * 两者不同，区域需求看的是岗位落在哪。{@code work_city} 是 {@code NOT NULL}，
     * 因此按市分组不会出现「空城市」这一桶。
     */
    @Select("SELECT v.work_city AS city, COUNT(*) AS post_count "
            + "FROM v_post_region_for_analysis v "
            + "WHERE v.stat_month >= #{from} AND v.stat_month <= #{to} "
            + "AND (#{province,jdbcType=VARCHAR} IS NULL OR v.province = #{province,jdbcType=VARCHAR}) "
            + "AND (#{enterpriseId,jdbcType=BIGINT} IS NULL OR v.enterprise_id = #{enterpriseId,jdbcType=BIGINT}) "
            + "AND (#{stdPositionId,jdbcType=BIGINT} IS NULL OR v.std_position_id = #{stdPositionId,jdbcType=BIGINT}) "
            + "AND (#{skillTagId,jdbcType=BIGINT} IS NULL OR EXISTS ("
            + "  SELECT 1 FROM post_skill_tag pst WHERE pst.post_id = v.post_id "
            + "  AND pst.skill_tag_id = #{skillTagId,jdbcType=BIGINT} AND pst.is_deleted = 0)) "
            + "GROUP BY v.work_city ORDER BY post_count DESC, v.work_city ASC")
    List<Map<String, Object>> postCountByCity(@Param("from") String from, @Param("to") String to,
                                              @Param("province") String province,
                                              @Param("enterpriseId") Long enterpriseId,
                                              @Param("stdPositionId") Long stdPositionId,
                                              @Param("skillTagId") Long skillTagId);

    /**
     * MET-10 数据质量：导入成功行数（分母）与其中已归入三类产业的岗位数（分子）。
     *
     * <p><b>分子＝已归入三类产业之一</b>（spec v3.14 的人类裁决；v3.19 补「其他」的处理）：
     * {@code std_position_id} 非空即该帖已落到一个标准岗位上——但 <b>v3.19 起
     * 「非空」不再等价于「软件相关」</b>：{@code std_position.category} 多了「其他」这个
     * 归一兜底类，落到「其他」的岗按定义就是投放不进前三类的岗，计入分子会让
     * 「软件相关占比」失去判别力。故本查询显式排除 {@code std_position_category = '其他'}
     * （读 {@code v_title_for_analysis}，analysis 没有 {@code std_position} 表权限）。
     * 未归一的帖同样不进分子——与 MET-09「未归一不进岗位维度」同口径。
     *
     * <p><b>分母只数成功行</b>（{@code v_import_row_for_analysis} 已在视图里过滤
     * {@code result = '成功'}）：失败行属于导入质量，不属于数据覆盖。
     *
     * <p><b>用导入时间做时间窗</b>：MET-10 问的是「这批导入的数据有多干净」，
     * 落在导入时刻上；用帖子发布时间会把「导入去年的帖」排除在当期质量之外。
     * 企业 / 岗位 / 技能三维对它不成立（导入质量与岗位筛选无关），故不接这三个条件——
     * 这是刻意不接，不是漏接。
     *
     * <p>LEFT JOIN 而不是 JOIN：帖子被软删（{@code is_deleted=1}）时它仍在分母里
     * （它确实被导入了），但不进分子——此时 {@code v.std_position_id} 为 NULL，自然被排除。
     */
    @Select("SELECT COUNT(*) AS imported_total, "
            + "COALESCE(SUM(CASE WHEN v.std_position_id IS NOT NULL "
            + "  AND (t.std_position_category IS NULL OR t.std_position_category <> '其他') "
            + "  THEN 1 ELSE 0 END), 0) AS software_related "
            + "FROM v_import_row_for_analysis r "
            + "LEFT JOIN v_post_for_analysis v ON v.post_id = r.post_id "
            + "LEFT JOIN v_title_for_analysis t ON t.job_title_id = v.job_title_id "
            + "WHERE r.created_at >= #{from} AND r.created_at < #{to}")
    Map<String, Object> importQualityCounts(@Param("from") String from, @Param("to") String to);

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

    /**
     * 单技能共现 Top N（D-31、AC-58；tasks 6.8.7）。
     *
     * <p><b>必须 join `v_post_for_analysis` 并按 {@code stat_month} 过滤</b>（v0.43 修）：
     * 原实现只查 {@code post_skill_tag} 自连接，收下 `from`/`to` 却不落地——实测同一 tag 的
     * `2026-01~2026-12` 与 `2020-01~2020-02` 返回逐字节相同的结果。「参数收了不用」比报表错
     * 更危险：页面显示得完全正常，用户会以为筛选生效了。
     *
     * <p><b>与 {@link #postsWithTag} 必须同一区间</b>：支持度 = 本方法返回的共现帖数 ÷ 该技能
     * 帖数。分母若仍是全量，比值会大于 1，而调用方的 {@code Math.min(1.0, …)} 会把它悄悄压成
     * 100%——那是「最正常的假象」。故两条 SQL 的 join 与区间条件必须逐字对齐。
     *
     * <p>`positionId` 经 {@code v.std_position_id} 落地；**没有区域条件**：视图未暴露
     * {@code province/city}（P-84 已裁撤该维度），收下不落地就是本条要修的同款缺陷。
     */
    @Select("SELECT b.skill_tag_id AS tag_id, st.name AS tag_name, "
            + "COUNT(DISTINCT a.post_id) AS co_count "
            + "FROM post_skill_tag a "
            + "JOIN v_post_for_analysis v ON v.post_id = a.post_id "
            + "JOIN post_skill_tag b ON b.post_id = a.post_id "
            + "  AND b.skill_tag_id <> a.skill_tag_id AND b.is_deleted = 0 "
            + "JOIN skill_tag st ON st.id = b.skill_tag_id AND st.is_deleted = 0 "
            + "WHERE a.skill_tag_id = #{tagId} AND a.is_deleted = 0 "
            + "AND v.stat_month >= #{from} AND v.stat_month <= #{to} "
            + "AND (#{stdPositionId,jdbcType=BIGINT} IS NULL "
            + "  OR v.std_position_id = #{stdPositionId,jdbcType=BIGINT}) "
            + "GROUP BY b.skill_tag_id, st.name ORDER BY co_count DESC LIMIT #{topN}")
    List<Map<String, Object>> cooccurrence(@Param("tagId") long tagId,
                                          @Param("from") String from, @Param("to") String to,
                                          @Param("stdPositionId") Long stdPositionId,
                                          @Param("topN") int topN);

    /** 支持度分母：该技能在**同一区间**出现过的帖数（与 {@link #cooccurrence} 同源同窗）。 */
    @Select("SELECT COUNT(DISTINCT pst.post_id) FROM post_skill_tag pst "
            + "JOIN v_post_for_analysis v ON v.post_id = pst.post_id "
            + "WHERE pst.skill_tag_id = #{tagId} AND pst.is_deleted = 0 "
            + "AND v.stat_month >= #{from} AND v.stat_month <= #{to} "
            + "AND (#{stdPositionId,jdbcType=BIGINT} IS NULL "
            + "  OR v.std_position_id = #{stdPositionId,jdbcType=BIGINT})")
    long postsWithTag(@Param("tagId") long tagId,
                      @Param("from") String from, @Param("to") String to,
                      @Param("stdPositionId") Long stdPositionId);

    /**
     * 缺口方向的支撑数：标签集合 → 去重帖数 / 去重企业数（tasks 3.11.3；AC-33、BI-11）。
     *
     * <p><b>为什么必须 {@code COUNT(DISTINCT)}：</b>一个缺口方向常含多个标签，
     * JOIN {@code post_skill_tag} 后一条帖会展开成多行；用 {@code COUNT(*)} 会把
     * 「一帖带三个标签」算成三个岗位，而虚高的数字会直接展示给用户，没人看得出它错了。
     * 这正是 {@code DemandTagSource} 端口注释里「收集合而不是逐个标签」的落地方式。
     *
     * <p><b>与 MET-09 同源（BI-11）：</b>表、时间列（{@code stat_month}）与两个可选条件都与
     * {@link #countPostsFiltered} 一致，只是把「单标签 EXISTS」换成「标签集合 IN」。
     * <b>刻意不叠 {@code filter.skillTagId}</b>：那是「用户只关心某个标签」，而缺口方向是
     * 多标签聚合，叠加会退化成交集，数字趋近 0 且语义不对。
     *
     * <p><b>没有区域条件</b>：同 {@link #countPostsFiltered}——{@code v_post_for_analysis}
     * 未暴露 {@code province / city}，该维度已由 P-84 裁撤。
     */
    @Select("<script>"
            + "SELECT COUNT(DISTINCT v.post_id) AS post_count, "
            + "COUNT(DISTINCT v.enterprise_id) AS enterprise_count "
            + "FROM v_post_for_analysis v "
            + "JOIN post_skill_tag pst ON pst.post_id = v.post_id AND pst.is_deleted = 0 "
            + "WHERE v.stat_month &gt;= #{from} AND v.stat_month &lt;= #{to} "
            + "<if test='enterpriseId != null'>AND v.enterprise_id = #{enterpriseId} </if>"
            + "<if test='stdPositionId != null'>AND v.std_position_id = #{stdPositionId} </if>"
            + "AND pst.skill_tag_id IN "
            + "<foreach item='id' collection='tagIds' open='(' separator=',' close=')'>#{id}</foreach>"
            + "</script>")
    Map<String, Object> gapSupport(@Param("from") String from,
                                   @Param("to") String to,
                                   @Param("enterpriseId") Long enterpriseId,
                                   @Param("stdPositionId") Long stdPositionId,
                                   @Param("tagIds") Collection<Long> tagIds);

    @Select("SELECT id, name FROM skill_tag WHERE is_deleted = 0 "
            + "AND tag_type = '外部技能标签' AND mapped_to_id IS NULL ORDER BY id")
    List<Map<String, Object>> unmappedTags();

    @Select("SELECT COUNT(*) FROM skill_tag WHERE is_deleted = 0 AND tag_type = '课程技能标签'")
    long countCourseTags();

    // -------------------------------------------------------------------------
    // 看板筛选栏的下拉选项（tasks 4.4.21；plan v0.67）。三条都只读 ti_analysis
    // 已有 SELECT 的对象，零授权变更、零新视图。
    // -------------------------------------------------------------------------

    /**
     * 启用中的标准岗位（岗位下拉）。
     *
     * <p>过滤条件与 `/governance/std-positions` 的 `findAllEnabled` 同口径：
     * 停用岗不参与排行（附录 B.2），列进下拉等于提供一个必然 0 行的选择。
     */
    @Select("SELECT id, name, category FROM std_position "
            + "WHERE status = '启用' AND is_deleted = 0 ORDER BY category, name")
    List<Map<String, Object>> enabledPositions();

    /**
     * 启用中的**外部**技能标签（技能下拉）。
     *
     * <p><b>必须限定 `tag_type='外部技能标签'`</b>：`query/summary` 的 `tagId` 按
     * `post_skill_tag.skill_tag_id` 过滤，而那里存的是抽取出来的外部标签。混入课程标签
     * 不会报错——它只会让用户选到一个永远 0 行的值，而页面显示成正常的「无符合条件数据」。
     */
    @Select("SELECT id, name, category FROM skill_tag "
            + "WHERE tag_type = '外部技能标签' AND is_deleted = 0 ORDER BY category, name")
    List<Map<String, Object>> enabledExternalTags();

    /**
     * 启用的企业（企业下拉；V16 已把 `ent_enterprise` 收敛为只读视图并授本账号）。
     *
     * <p>只取 id 与名称：省份 / 城市 / 赛道对下拉没用，多带一列就多一列可被误用的字段。
     * <b>调用方必须先判数据范围</b>——教师不得看到校外企业列表（BI-08），这是接口层的
     * 职责，不是 SQL 的。
     */
    @Select("SELECT enterprise_id AS id, name FROM v_enterprise_for_analysis ORDER BY name")
    List<Map<String, Object>> enabledEnterprises();
}
