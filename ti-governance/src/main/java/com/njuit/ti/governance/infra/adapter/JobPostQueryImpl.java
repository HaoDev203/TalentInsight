package com.njuit.ti.governance.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.governance.domain.PostRecord;
import com.njuit.ti.governance.domain.repository.JobPostQuery;
import com.njuit.ti.governance.infra.mapper.JobPostLookupMapper;
import com.njuit.ti.governance.infra.po.JobPostPO;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * {@link JobPostQuery} 的只读实现（tasks 5.1.2，P-43）。
 *
 * <p>治理侧对 {@code job_post} 只有 SELECT 权限：追溯、质检、清洗都要读原帖，
 * 但任何写操作都必须回采集域走内部接口（plan 4.1 规则 1「谁的实体谁写」）。
 */
@Profile("!test")
@Repository
public class JobPostQueryImpl implements JobPostQuery {

    private final JobPostLookupMapper mapper;

    public JobPostQueryImpl(JobPostLookupMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<PostRecord> findByIds(Collection<Long> postIds) {
        if (postIds == null || postIds.isEmpty()) {
            return List.of();
        }
        return mapper.selectBatchIds(postIds).stream().map(JobPostQueryImpl::toDomain).toList();
    }

    @Override
    public Optional<PostRecord> findById(long postId) {
        return Optional.ofNullable(mapper.selectById(postId)).map(JobPostQueryImpl::toDomain);
    }

    private static PostRecord toDomain(JobPostPO po) {
        SourceChannel channel = SourceChannel.of(po.sourceChannel)
                .orElseThrow(() -> new IllegalStateException("job_post.source_channel 取值非法：" + po.sourceChannel));
        // 学历/经验是 NOT NULL DEFAULT '未标注'（DB-CF-07），读不出来只能说明列被改过
        EducationLevel education = EducationLevel.of(po.education)
                .orElseThrow(() -> new IllegalStateException("job_post.education 取值非法：" + po.education));
        ExperienceLevel experience = ExperienceLevel.of(po.experience)
                .orElseThrow(() -> new IllegalStateException("job_post.experience 取值非法：" + po.experience));
        return new PostRecord(po.id, po.jobTitleId, channel, po.sourceUrl, po.externalNo,
                po.originalPublishTime, po.collectTime, po.enterpriseNameRaw, po.titleNameRaw,
                po.workCity, po.headcount, po.salaryMin, po.salaryMax, education, experience,
                po.snapshotVersion == null ? 0 : po.snapshotVersion);
    }
}
