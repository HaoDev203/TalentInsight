package com.njuit.ti.governance.interfaces.dto;

/**
 * 未映射外部标签视图（`GET /tags/unmapped`；plan 6.2；tasks 4.3.5/4.3.6）。
 *
 * <p>`postCount` 是 AC-20「未映射的词计入紧缺」的入口数据，也是 6.7.4 页面排序的依据：
 * 运营先处理被引用最多的词，紧缺口径的失真面才收得最快。零引用给 0 而不是 null——
 * null 在排序里会排到最前，把最该处理的词挤到后面。
 *
 * <p><b>建议只读已落库的列，不在取列表时调模型</b>（v4.89）：`suggestedId` /
 * `suggestedScore` 来自 `skill_tag.map_suggested_id/score`，由 `POST /tags/suggest`
 * 写入。打开页面调一次模型既慢又贵，还会把建议列刷成同一个批次的产物；
 * 模型给出的 reason / decision 只在本次 suggest 响应里返回，刷新后不臆造回来。
 *
 * @param id             外部技能标签 id
 * @param name           标签名（原文，不做归一显示——归一名只用于去重，不用于展示）
 * @param category       分类维度（技能 / 工具 / 工程能力，单值，CK-31）
 * @param postCount      引用该标签的发布帖数
 * @param suggestedId    已落库的系统建议目标课程标签 id；无建议为 null
 * @param suggestedScore 建议置信度 0~1；无建议为 null
 */
public record UnmappedTagVO(Long id, String name, String category, int postCount,
                            Long suggestedId, Double suggestedScore) {
}
