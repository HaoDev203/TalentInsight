package com.njuit.ti.governance.domain.repository;

import java.util.List;

/**
 * 企业最近 N 条 JD 的只读投影（T-04、REQ-41、AC-48）。
 *
 * <p>只取岗位名与已抽技能词，不取 JD 全文——赛道判定看的是整体方向，全文既超上下文又无增益。
 */
public interface EnterpriseJdReader {

    /** @param limit 最近 N 条；不足按实有给，一条都没有时调用方不调模型 */
    List<JdFeature> recentJds(long enterpriseId, int limit);

    /** @param skills 已抽取技能词（可空数组） */
    record JdFeature(String title, List<String> skills) {
        public JdFeature {
            if (title == null || title.isBlank()) {
                throw new IllegalArgumentException("岗位名不能为空");
            }
            skills = skills == null ? List.of() : List.copyOf(skills);
        }
    }
}
