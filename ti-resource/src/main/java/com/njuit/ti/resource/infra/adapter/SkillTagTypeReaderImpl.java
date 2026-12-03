package com.njuit.ti.resource.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.enums.TagType;
import com.njuit.ti.resource.domain.port.SkillTagTypeReader;
import com.njuit.ti.resource.infra.mapper.SkillTagTypeViewMapper;
import com.njuit.ti.resource.infra.po.SkillTagTypeViewPO;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * {@link SkillTagTypeReader} 的视图实现（tasks 5.1.4）。
 *
 * <p>读的是 {@code v_skill_tag_type_for_resource} 而不是 {@code skill_tag} 表：
 * ti_resource 对 skill_tag 没有任何权限（plan 4.1 规则 2「跨服务读只授视图」）。
 *
 * <p><b>查不到的标签不进结果 Map</b>：调用方据此判定「标签不存在」并拒收，
 * 补一个默认值会让不存在的外部标签被当成课程标签写进 kp_skill_tag（DC-06 当场破）。
 */
@Profile("!test")
@Repository
public class SkillTagTypeReaderImpl implements SkillTagTypeReader {

    private final SkillTagTypeViewMapper mapper;

    public SkillTagTypeReaderImpl(SkillTagTypeViewMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Map<Long, TagType> types(Collection<Long> tagIds) {
        if (tagIds == null || tagIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, TagType> result = new HashMap<>();
        for (SkillTagTypeViewPO row : mapper.selectList(
                Wrappers.<SkillTagTypeViewPO>query().in("skill_tag_id", tagIds))) {
            TagType.of(row.tagType).ifPresent(type -> result.put(row.skillTagId, type));
        }
        return result;
    }
}
