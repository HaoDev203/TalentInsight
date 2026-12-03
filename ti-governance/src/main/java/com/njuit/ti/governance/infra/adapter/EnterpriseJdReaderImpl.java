package com.njuit.ti.governance.infra.adapter;

import com.njuit.ti.governance.domain.repository.EnterpriseJdReader;
import com.njuit.ti.governance.infra.mapper.JobPostLookupMapper;
import com.njuit.ti.governance.infra.po.JobPostPO;
import com.njuit.ti.governance.infra.po.PostSkillNamePO;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link EnterpriseJdReader} 的 MySQL 实现（tasks 5.1.2）。
 *
 * <p>两次查询而不是一条 join + 手工去重：帖与标签是一对多，join 回来的结果要按帖分组，
 * 分组后的标签顺序会随索引走，判断「特征是否稳定」时反而多一层不确定。
 * 帖子少（limit ≤ 30）时两条 SQL 的开销可以忽略。
 */
@Profile("!test")
@Repository
public class EnterpriseJdReaderImpl implements EnterpriseJdReader {

    private final JobPostLookupMapper posts;

    public EnterpriseJdReaderImpl(JobPostLookupMapper posts) {
        this.posts = posts;
    }

    @Override
    public List<JdFeature> recentJds(long enterpriseId, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        List<JobPostPO> rows = posts.recentPostsByEnterprise(enterpriseId, limit);
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, List<String>> tagsByPost = new HashMap<>();
        for (PostSkillNamePO row : posts.tagNamesByPosts(rows.stream().map(p -> p.id).toList())) {
            tagsByPost.computeIfAbsent(row.postId, k -> new ArrayList<>()).add(row.tagName);
        }
        List<JdFeature> result = new ArrayList<>(rows.size());
        for (JobPostPO row : rows) {
            // 标题为空的帖子无法构成特征（JdFeature 会拒绝），直接跳过而不是塞个占位标题
            if (row.titleNameRaw == null || row.titleNameRaw.isBlank()) {
                continue;
            }
            result.add(new JdFeature(row.titleNameRaw, tagsByPost.getOrDefault(row.id, List.of())));
        }
        return result;
    }
}
