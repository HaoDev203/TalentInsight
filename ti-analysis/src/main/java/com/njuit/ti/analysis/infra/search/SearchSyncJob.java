package com.njuit.ti.analysis.infra.search;

import com.njuit.ti.common.search.SearchGateway;
import com.njuit.ti.common.search.SearchGateway.SearchHit;
import com.njuit.ti.common.search.SearchGateway.SearchQuery;
import org.springframework.beans.factory.annotation.Qualifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * MySQL/ES 每日对账（tasks 5.6.4；TR-04）。
 *
 * <p>只读比对：发现差异仅 WARN 告警，绝不调用索引写入/删除接口自动修复。
 * 没有 ES 的日常环境不装配本类（profile=es）。
 */
@Profile("es")
@Component
public class SearchSyncJob {

    private static final Logger log = LoggerFactory.getLogger(SearchSyncJob.class);
    private final SearchGateway mysql;
    private final SearchGateway es;

    public SearchSyncJob(@Qualifier("mysqlSearchGateway") SearchGateway mysql,
                         @Qualifier("elasticsearchSearchGateway") SearchGateway es) {
        this.mysql = mysql;
        this.es = es;
    }

    public SyncResult syncOnce(List<String> keywords) {
        int missing = 0;
        int extra = 0;
        for (String keyword : keywords) {
            SearchQuery query = new SearchQuery(keyword, 1000);
            Set<String> mysqlIds = ids(mysql.search(query));
            Set<String> esIds = ids(es.search(query));
            Set<String> missingInEs = difference(mysqlIds, esIds);
            Set<String> extraInEs = difference(esIds, mysqlIds);
            missing += missingInEs.size();
            extra += extraInEs.size();
            if (!missingInEs.isEmpty() || !extraInEs.isEmpty()) {
                log.warn("检索索引对账差异 keyword={} missingInEs={} extraInEs={}；仅告警，不自动改写",
                        keyword, missingInEs, extraInEs);
            }
        }
        return new SyncResult(keywords.size(), missing, extra);
    }

    private static Set<String> ids(List<SearchHit> hits) {
        Set<String> ids = new LinkedHashSet<>();
        for (SearchHit hit : hits) {
            ids.add(hit.id());
        }
        return ids;
    }

    private static Set<String> difference(Set<String> left, Set<String> right) {
        Set<String> result = new LinkedHashSet<>(left);
        result.removeAll(right);
        return result;
    }

    public record SyncResult(int checkedKeywords, int missingInEs, int extraInEs) {
    }
}
