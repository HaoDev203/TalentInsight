package com.njuit.ti.common.search;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** tasks 5.6.1：MySQL 与 ES 同 id 集合；真实 ES 用例显式禁用并注明原因。 */
class SearchGatewayTest {

    @Test
    void mysqlAndEsReturnSameIdSet() {
        SearchGateway mysql = new MysqlFullTextSearchGateway((keyword, limit) ->
                List.of("11", "22", "33"));
        SearchGateway es = new ElasticsearchSearchGateway("http://es.local:9200", "posts", 1000,
                (baseUrl, path, body, timeout) -> """
                        {"hits":{"hits":[
                          {"_id":"33"},{"_id":"11"},{"_id":"22"}
                        ]}}
                        """);

        assertThat(mysql.search(new SearchGateway.SearchQuery("Java", 10)))
                .extracting(SearchGateway.SearchHit::id)
                .containsExactlyInAnyOrder("11", "22", "33");
        assertThat(es.search(new SearchGateway.SearchQuery("Java", 10)))
                .extracting(SearchGateway.SearchHit::id)
                .containsExactlyInAnyOrder("11", "22", "33");
    }

    @Test
    void queryValidationRejectsNonPositiveLimit() {
        org.assertj.core.api.Assertions.assertThatIllegalArgumentException()
                .isThrownBy(() -> new SearchGateway.SearchQuery("Java", 0));
    }

    @Disabled("虚机未部署 ES 8.x；启用 profile=es 并部署同主版本服务端后，移除本注解跑真实契约")
    @Test
    void realElasticsearchContract() {
        SearchGateway es = new ElasticsearchSearchGateway("http://127.0.0.1:9200", "posts", 3000);
        assertThat(es.search(new SearchGateway.SearchQuery("Java", 10))).isNotNull();
    }
}
