package com.njuit.ti.resource.interfaces.dto;

import java.util.List;

/**
 * 知识技能点请求（`POST/PUT /knowledge-points`；plan 6.2；tasks 3.10.4）。
 *
 * <p>tagIds 是多值（D-18 两层标签）；为空表示「未关联标签」，按 AC-59 显式标记且不进覆盖率分母。
 */
public record KnowledgePointRequest(
        Long courseId,
        String code,
        String name,
        List<Long> tagIds) {
}
