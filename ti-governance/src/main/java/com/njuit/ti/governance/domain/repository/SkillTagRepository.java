package com.njuit.ti.governance.domain.repository;

import com.njuit.ti.governance.domain.SkillTag;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 技能标签仓储端口（`skill_tag` 聚合根；BI-05 一词一条、BI-10 映射单向）。
 *
 * <p>对应三处调用点：3.4.5 取未映射的外部标签给建议、3.4.6 导入基线词表并
 * 条件确认映射、（3.4.9 `ShortageService` 经 2.4.x 口径取紧缺数时复用前两个）；
 * v4.89 起增加 4.3.10 的课程标签基线维护（新建 / 停用）。
 *
 * <p>三处刻意约束：
 * <ol>
 *   <li>**映射确认是条件更新**（`mapped_to_id IS NULL`）且返回 boolean：AC-55 规定
 *       「未确认等同未映射」，若允许覆盖，一条被人明确否掉的映射会被下一次建议悄悄改掉，
 *       而留痕列只留最后一个人的名字；</li>
 *   <li>**批量导入仍走 `saveAll`**：基线词表整批导入（OI-13），逐条写会诱导
 *       「边导边用」，导入中断时词表处于半截状态而无从判断。v4.89 另开
 *       {@link #insertCourseTag} 单条入口，专供 spec 4.4「课程技能标签基线维护」的人工新建——
 *       它与批量导入是两种动作，不复用同一个方法，也不会把基线词表的来源混进来；</li>
 *   <li>**建议与确认分两列**：`saveSuggestion` 只写 `map_suggested_*`，
 *       `confirmMapping` 才写 `mapped_to_id`（BI-10）。</li>
 * </ol>
 *
 * <p>唯一键 `uk_tag_name_norm (name_norm, is_deleted)`：同名词不建第二行（BI-05）。
 *
 * <p>对应 tasks 2.5.1 / 4.3.10。
 */
public interface SkillTagRepository {

    /**
     * 取未映射的外部技能标签（`tag_type='外部技能标签' AND mapped_to_id IS NULL`）。
     *
     * <p>调用方：tasks 3.4.5 `TagMappingService`（生成映射建议）、3.4.9 `ShortageService`（紧缺口径）、
     * tasks 4.3.6 `TagQueryService`（标签映射页的列表与分页）。
     *
     * @param offset 跳过行数，{@code >= 0}
     * @param limit  本页最多行数，必须为正
     */
    PageSlice<SkillTag> findUnmappedExternal(int offset, int limit);

    /**
     * 一批标签各被多少条发布帖引用（频次），键为标签 id。
     *
     * <p>调用方：tasks 4.3.5 `TagQueryService`（映射页按频次排序，让运营先处理最常见的词）。
     *
     * <p>**为什么不塞进 {@link SkillTag} 聚合。**频次是 `post_skill_tag` 上的聚合结果，
     * 不是标签自身的属性：它随采集每天变，而标签一旦建立就基本不动。放进聚合会让
     * 「保存一个标签」顺带把某个瞬间的频次写进表，第二天就成了过期数字。
     *
     * <p>返回的 map **不含零引用的标签**（SQL 里 `INNER JOIN` 的天然结果）——
     * 调用方应把缺失键当 0 处理，而不是当「没查到」。
     */
    Map<Long, Integer> countPosts(Collection<Long> tagIds);

    /**
     * 按 id 取聚合（映射前校验目标是不是课程标签）。
     *
     * <p>调用方：tasks 3.4.5 / 3.4.6 `TagMappingService`。
     */
    Optional<SkillTag> findById(long tagId);

    /**
     * 条件确认映射（方向只能外部 → 课程，DC-06）。
     *
     * <p>调用方：tasks 3.4.6 `TagMappingService`。
     *
     * @return true = 写入成功；false = 该标签已有映射（调用方翻译成 40901）
     */
    boolean confirmMapping(long tagId, long mappedToId, long confirmedBy, LocalDateTime at);

    /**
     * 取**启用中**的课程技能标签候选（T-02 的唯一允许目标集合）。
     *
     * <p>调用方：tasks 3.4.5 / 3.4.6 `TagMappingService`、4.3.10 课程标签下拉。
     * 模型编造的 targetTagId 必须能与这批候选对账，端口因此只返回课程标签；
     * 停用的标签（v4.89）不再进入候选，但历史映射仍可查。
     */
    List<SkillTag> findCourseTags(int limit);

    /**
     * 保存映射建议（{@code map_suggested_id} / {@code map_suggested_score}）。
     *
     * <p>调用方：tasks 3.4.6。**只写建议列，不写 {@code mapped_to_id}**——
     * 未确认等同未映射（AC-55），把建议直接落到映射列会污染紧缺统计。
     */
    void saveSuggestion(long tagId, long targetTagId, double confidence);

    /**
     * 整批导入标签（基线词表 / 抽取产出的新词）。
     *
     * <p>调用方：tasks 3.4.6 `TagMappingService`（基线词表导入，词表来自数据不来自代码）。
     */
    void saveAll(List<SkillTag> tags);

    /**
     * 人工新建一条课程技能标签，返回带自增 id 的实体（spec 4.4「课程技能标签基线维护」）。
     *
     * <p>与 {@link #saveAll} 的区别不是「一条 vs 一批」，而是**动作不同**：这是使用者在页面上
     * 录入基线词，需要立刻拿到 id 回填下拉；批量导入是数据初始化，不关心单行 id。
     * 同名（归一后）由唯一键挡住，实现须把数据库唯一键冲突翻成 40901，不吞异常。
     */
    SkillTag insertCourseTag(SkillTag tag);

    /**
     * 停用课程技能标签（软删 `is_deleted=1`）。
     *
     * <p>停用后不再进入 {@link #findCourseTags} 的候选与前端下拉，但已有 `mapped_to_id`
     * 的历史数据保留（口径同附录 B.2 的停用标准岗位）。
     *
     * @return true = 本次停用成功；false = 标签不存在 / 不是课程标签 / 已停用
     */
    boolean disableCourseTag(long tagId);
}
