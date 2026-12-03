package com.njuit.ti.common.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Elasticsearch 检索实现（tasks 5.6.3；profile=es）。
 *
 * <p><b>只检索、不统计</b>：请求体只有 query/size，类中没有任何 aggregation 调用，
 * 从结构上保证 ES 不会成为第二个指标口径来源（DV-02、BI-11）。
 *
 * <p>零新增依赖：JDK HttpClient 发请求，ti-common 已有的 Jackson 解析响应。
 * 传输失败显式抛异常，不返回空列表伪装「没搜到」。
 */
public final class ElasticsearchSearchGateway implements SearchGateway {

    private final ObjectMapper mapper = new ObjectMapper();
    private final String baseUrl;
    private final String index;
    private final long timeoutMs;
    private final EsTransport transport;

    public ElasticsearchSearchGateway(String baseUrl, String index, long timeoutMs) {
        this(baseUrl, index, timeoutMs, new JdkEsTransport());
    }

    ElasticsearchSearchGateway(String baseUrl, String index, long timeoutMs, EsTransport transport) {
        this.baseUrl = Objects.requireNonNull(baseUrl, "ES 地址不能为空").replaceAll("/+$", "");
        this.index = Objects.requireNonNull(index, "ES 索引不能为空");
        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("ES 超时必须为正：" + timeoutMs);
        }
        this.timeoutMs = timeoutMs;
        this.transport = Objects.requireNonNull(transport, "ES 传输器不能为空");
    }

    @Override
    public List<SearchHit> search(SearchQuery query) {
        Objects.requireNonNull(query, "检索条件不能为空");
        String body = requestBody(query);
        try {
            String response = transport.send(baseUrl, "/" + index + "/_search", body, timeoutMs);
            JsonNode hits = mapper.readTree(response).path("hits").path("hits");
            if (!hits.isArray()) {
                throw new IllegalStateException("ES 响应缺少 hits.hits 数组");
            }
            List<SearchHit> result = new ArrayList<>(hits.size());
            for (JsonNode hit : hits) {
                String id = hit.path("_id").asText("");
                if (!id.isBlank()) {
                    result.add(new SearchHit(id));
                }
            }
            return List.copyOf(result);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("ES 检索失败：" + e.getMessage(), e);
        }
    }

    private String requestBody(SearchQuery query) {
        ObjectNode root = mapper.createObjectNode();
        root.put("size", query.limit());
        ObjectNode queryNode = root.putObject("query");
        queryNode.putObject("match").put("title", query.keyword());
        return root.toString();
    }

    private static final class JdkEsTransport implements EsTransport {
        private final HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();

        @Override
        public String send(String baseUrl, String path, String jsonBody, long timeoutMs) throws Exception {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + path))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                throw new IllegalStateException("ES HTTP " + response.statusCode() + "：" + response.body());
            }
            return response.body();
        }
    }
}
