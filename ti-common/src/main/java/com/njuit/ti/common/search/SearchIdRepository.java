package com.njuit.ti.common.search;

import java.util.List;

/**
 * MySQL 检索的数据访问端口（tasks 5.6.2）。
 *
 * <p>放端口而不是让 {@link MysqlFullTextSearchGateway} 直接拿 JdbcTemplate/MyBatis，
 * 是为了让 ti-common 不依赖具体持久层，也让 5.6.1 的契约测试用内存替身即可跑通。
 * 生产实现由 ti-analysis 提供（只查授权视图，不直接查 job_post）。
 */
public interface SearchIdRepository {

    /** 按关键词查文档 id；实现必须自己去重并限制在 limit 内。 */
    List<String> searchIds(String keyword, int limit);
}
