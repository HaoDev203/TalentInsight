package com.njuit.ti.analysis.infra.adapter;

import com.njuit.ti.analysis.domain.port.ShortageSource;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.infra.mapper.AnalysisQueryMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/**
 * 紧缺口径（BI-10：筛选范围内未映射的外部标签数）。
 *
 * <p>维护状态只判「课程标签基线有没有」：映射规则表已裁撤（DB-CUT），NO_MAPPING_RULES
 * 本期不会出现。下钻明细行需要 post_skill_tag 的帖子 id 与原文片段，本期返回空列表并登记缺口，
 * 不把「标签级聚合」伪装成「帖子级下钻」——两者粒度不同，混在一起会让 AC-46 的追溯失效。
 */
@Profile("!test")
@Repository
public class ShortageSourceImpl implements ShortageSource {

    private final AnalysisQueryMapper mapper;

    public ShortageSourceImpl(AnalysisQueryMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Snapshot load(MetricFilter filter) {
        if (mapper.countCourseTags() == 0) {
            return new Snapshot(MaintenanceState.NO_COURSE_TAGS, 0, List.of());
        }
        List<Map<String, Object>> rows = mapper.unmappedTags();
        return new Snapshot(MaintenanceState.READY, rows.size(), List.of());
    }
}
