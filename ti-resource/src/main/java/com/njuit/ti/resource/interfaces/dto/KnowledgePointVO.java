package com.njuit.ti.resource.interfaces.dto;

import com.njuit.ti.resource.domain.KnowledgePoint;

import java.util.List;

/**
 * 知识技能点视图（`GET /knowledge-points`；plan 6.2；tasks 4.5.2、AC-59）。
 *
 * <p><b>`tagState` 是判据要求的一等字段。</b>「未关联标签」是**独立状态**而不是空数组
 * （DC-10）：它与「维护后清空」在统计上含义相反，前者不进覆盖率分母。若接口只给
 * `tagCount=0`，前端无法区分，界面会把「尚未维护」显示成空白——所以这里显式给中文标记，
 * 已关联时为 `null`（不是空串：空串会被渲染成一个空标签）。
 *
 * @param tagCount  关联的课程技能标签数（多值，D-18 两层标签）
 * @param tagState  未关联时为 `未关联标签`，已关联时为 `null`
 */
public record KnowledgePointVO(Long id, Long courseId, String code, String name,
                               int tagCount, String tagState,
                               List<Long> tagIds) {

    public KnowledgePointVO {
        tagIds = List.copyOf(tagIds);
    }

    /**
     * @param marker 未关联时的标记文案，由 `KnowledgePointService.UNLINKED_MARKER` 提供——
     *               文案只在一个地方定义，接口层不另写一份，否则改文案要改两处
     */
    public static KnowledgePointVO of(KnowledgePoint point, String marker) {
        return new KnowledgePointVO(point.id(), point.courseId(), point.code(), point.name(),
                point.skillTags().size(), point.isTagged() ? null : marker,
                point.skillTags().stream().map(tag -> tag.id()).toList());
    }
}
