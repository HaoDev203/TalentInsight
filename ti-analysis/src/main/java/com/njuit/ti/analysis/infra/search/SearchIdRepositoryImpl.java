package com.njuit.ti.analysis.infra.search;

import com.njuit.ti.analysis.infra.mapper.AnalysisQueryMapper;
import com.njuit.ti.common.search.SearchIdRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/** MySQL 检索适配：只查 ti_analysis 有 SELECT 的 v_title_for_analysis（5.6.2）。 */
@Profile("!test")
@Repository
public class SearchIdRepositoryImpl implements SearchIdRepository {

    private final AnalysisQueryMapper mapper;

    public SearchIdRepositoryImpl(AnalysisQueryMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<String> searchIds(String keyword, int limit) {
        return mapper.searchTitles(keyword, limit).stream()
                .map(row -> String.valueOf(((Number) row.get("job_title_id")).longValue()))
                .toList();
    }
}
