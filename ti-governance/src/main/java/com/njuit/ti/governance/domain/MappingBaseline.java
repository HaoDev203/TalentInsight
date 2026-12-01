package com.njuit.ti.governance.domain;

import java.util.Objects;

/**
 * 外部词 → 课程标签的基线词表项（OI-13：词表来自导入数据，不在代码里硬编码）。
 *
 * <p>只用于「归一后名称精确相等」这条最高置信通道；其余词走 T-02 模型建议。
 */
public record MappingBaseline(String externalName, long courseTagId) {

    public MappingBaseline {
        Objects.requireNonNull(externalName, "外部词不能为空");
    }

    public String normalizedName() {
        return SkillTag.normalizeName(externalName);
    }
}
