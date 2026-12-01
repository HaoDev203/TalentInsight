package com.njuit.ti.resource.domain.port;

import com.njuit.ti.common.enums.TagType;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** {@link SkillTagTypeReader} 的测试替身：按登记的类型回答，未登记即「不存在」。 */
public final class FakeSkillTagTypeReader implements SkillTagTypeReader {

    private final Map<Long, TagType> registry = new LinkedHashMap<>();

    public FakeSkillTagTypeReader withTag(long tagId, TagType type) {
        registry.put(tagId, type);
        return this;
    }

    public FakeSkillTagTypeReader clear() {
        registry.clear();
        return this;
    }

    @Override
    public Map<Long, TagType> types(Collection<Long> tagIds) {
        Map<Long, TagType> result = new LinkedHashMap<>();
        if (tagIds == null) {
            return result;
        }
        for (Long tagId : tagIds) {
            TagType type = registry.get(tagId);
            if (type != null) {
                result.put(tagId, type);
            }
        }
        return result;
    }
}
