package com.njuit.ti.common.search;

import java.util.List;
import java.util.Objects;

/**
 * MySQL 检索实现（开发默认，tasks 5.6.2；plan 2.3 DV-07）。
 *
 * <p>当前用授权视图上的 LIKE 查询作为「全文检索」的轻量降级：课程项目不要求
 * 额外建 FULLTEXT 索引，且虚机日常不启 ES。接口仍是 SearchGateway，启用 ES
 * 只换 Bean，不改调用点。
 */
public final class MysqlFullTextSearchGateway implements SearchGateway {

    private final SearchIdRepository repository;

    public MysqlFullTextSearchGateway(SearchIdRepository repository) {
        this.repository = Objects.requireNonNull(repository, "检索数据访问端口不能为空");
    }

    @Override
    public List<SearchHit> search(SearchQuery query) {
        Objects.requireNonNull(query, "检索条件不能为空");
        return repository.searchIds(query.keyword(), query.limit()).stream()
                .distinct()
                .map(SearchHit::new)
                .toList();
    }
}
