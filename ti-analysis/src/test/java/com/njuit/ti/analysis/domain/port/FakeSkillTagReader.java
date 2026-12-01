package com.njuit.ti.analysis.domain.port;

import java.util.LinkedHashSet;
import java.util.Set;

/** {@link SkillTagReader} 的测试替身：按登记的 id 集合回答存在性。 */
public final class FakeSkillTagReader implements SkillTagReader {

    private final Set<Long> known = new LinkedHashSet<>();
    private Long lastQueried;

    public FakeSkillTagReader withTag(long tagId) {
        known.add(tagId);
        return this;
    }

    @Override
    public boolean exists(long tagId) {
        lastQueried = tagId;
        return known.contains(tagId);
    }

    /** 最后一次被问到的 id，用于断言「先查存在性再查共现」这条顺序。 */
    public Long lastQueried() {
        return lastQueried;
    }
}
