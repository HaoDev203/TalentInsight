package com.njuit.ti.analysis.infra.search;

import com.njuit.ti.common.search.SearchGateway;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 5.6.4：差异被报告，且类结构上没有写接口可调用（只读对账）。 */
class SearchSyncJobTest {

    @Test
    void reportsDifferenceWithoutFixingIt() {
        SearchGateway mysql = query -> List.of(new SearchGateway.SearchHit("1"),
                new SearchGateway.SearchHit("2"));
        SearchGateway es = query -> List.of(new SearchGateway.SearchHit("2"),
                new SearchGateway.SearchHit("3"));
        SearchSyncJob job = new SearchSyncJob(mysql, es);

        SearchSyncJob.SyncResult result = job.syncOnce(List.of("Java"));

        assertThat(result.checkedKeywords()).isEqualTo(1);
        assertThat(result.missingInEs()).isEqualTo(1);
        assertThat(result.extraInEs()).isEqualTo(1);
        // 两侧数据仍是原样：Job 没有任何写入入口，差异保留待人工确认。
        assertThat(mysql.search(new SearchGateway.SearchQuery("Java", 10))).hasSize(2);
        assertThat(es.search(new SearchGateway.SearchQuery("Java", 10))).hasSize(2);
    }
}
