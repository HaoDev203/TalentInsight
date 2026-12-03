package com.njuit.ti.governance.infra.adapter;

import com.njuit.ti.governance.domain.repository.AiJudgeSampleReader;
import com.njuit.ti.governance.infra.mapper.JobPostLookupMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * {@link AiJudgeSampleReader} 的 MySQL 实现（tasks 5.1.2）。
 *
 * <p>取样只取「有正文」的帖子：JD 为空的记录喂给模型只会得到一段编出来的判定，
 * 而这种判定在结果上与真判定没有区别——故在 SQL 里就排掉，不让它进样本池。
 */
@Profile("!test")
@Repository
public class AiJudgeSampleReaderImpl implements AiJudgeSampleReader {

    private final JobPostLookupMapper posts;

    public AiJudgeSampleReaderImpl(JobPostLookupMapper posts) {
        this.posts = posts;
    }

    @Override
    public List<String> samples(long positionId, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        return posts.recentJdTextsByPosition(positionId, limit);
    }
}
