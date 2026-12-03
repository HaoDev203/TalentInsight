package com.njuit.ti.common.search;

import java.util.List;
import java.util.Objects;

/**
 * 检索端口（tasks 5.6.2；ARCH-AD-02、DV-02/DV-07）。
 *
 * <p>只暴露「按关键词找文档」的检索语义，刻意不含 count / aggregate / groupBy。
 * ES 与 MySQL 只是同一契约的两个可替换实现；统计一律走 MySQL 视图（BI-11），
 * 在类型层把统计方法拿掉，比在代码评审里叮嘱「不要用 ES 统计」可靠。
 */
public interface SearchGateway {

    /** 返回命中文档的 id，顺序不做业务承诺；调用方需要集合语义时自行去重比对。 */
    List<SearchHit> search(SearchQuery query);

    record SearchQuery(String keyword, int limit) {
        public SearchQuery {
            keyword = keyword == null ? "" : keyword.trim();
            if (limit <= 0) {
                throw new IllegalArgumentException("检索条数必须为正：" + limit);
            }
        }
    }

    record SearchHit(String id) {
        public SearchHit {
            Objects.requireNonNull(id, "检索命中 id 不能为空");
            if (id.isBlank()) {
                throw new IllegalArgumentException("检索命中 id 不能为空白");
            }
        }
    }
}
