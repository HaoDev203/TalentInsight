package com.njuit.ti.governance.interfaces.dto;

/**
 * 新建课程技能标签请求（`POST /governance/tags/course-tags`；tasks 4.3.10）。
 *
 * @param name     标签名（原文；服务端按 `SkillTag.normalizeName` 归一后查唯一键）
 * @param category 分类维度中文码值：技能 / 工具 / 工程能力（`TagDimension`，CK-31 单值）
 */
public record CourseTagCreateRequest(String name, String category) {
}
