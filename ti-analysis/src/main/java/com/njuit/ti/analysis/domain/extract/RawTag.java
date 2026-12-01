package com.njuit.ti.analysis.domain.extract;

import com.njuit.ti.common.enums.TagDimension;

import java.util.Objects;

/**
 * T-01 产出的原文标签（未标准化）。
 *
 * <p>保留模型给的原词与原文片段；标准化（归一、映射课程标签）是 T-02 的事，此处不合并，
 * 否则「抽错」与「映射错」在同一行里无法归因。归一化由后续环节负责，本类不改写 name。
 *
 * @param evidence 原文片段；可空——evidence 缺失不是丢弃标签的理由（ai-prompts §1.4）
 */
public record RawTag(String name, TagDimension dimension, String evidence) {

    public RawTag {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("标签名不能为空");
        }
        Objects.requireNonNull(dimension, "标签分类维度不能为空");
    }
}
