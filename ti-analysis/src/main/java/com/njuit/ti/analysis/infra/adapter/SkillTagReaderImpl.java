package com.njuit.ti.analysis.infra.adapter;

import com.njuit.ti.analysis.domain.port.SkillTagReader;
import com.njuit.ti.analysis.infra.mapper.AnalysisQueryMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

/** 技能标签存在性（skill_tag，V2 已授 SELECT）。 */
@Profile("!test")
@Repository
public class SkillTagReaderImpl implements SkillTagReader {

    private final AnalysisQueryMapper mapper;

    public SkillTagReaderImpl(AnalysisQueryMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean exists(long tagId) {
        return tagId > 0 && mapper.countTagById(tagId) > 0;
    }
}
