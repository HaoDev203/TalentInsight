package com.njuit.ti.collection.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.collection.domain.JobPost;
import com.njuit.ti.collection.domain.repository.JobPostRepository;
import com.njuit.ti.collection.infra.mapper.JobPostMapper;
import com.njuit.ti.collection.infra.po.JobPostPO;
import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.enums.SkillExtractState;
import com.njuit.ti.common.enums.SourceChannel;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * {@link JobPostRepository} 的 MySQL 实现（tasks 5.1.1）。
 *
 * <p><b>判重靠 {@code url_hash} 而不是 {@code source_url}</b>：唯一键是
 * {@code uk_post_url(source_channel, url_hash)}，长 URL 直接进索引会超键长上限。
 * 这也解释了为什么 {@link #findBySourceKey} 必须先算哈希再查——按原文查永远查不到，
 * 而「查不到」在这个场景里意味着**每条重复帖都被当成新帖入库**，是最难发现的一类错。
 *
 * <p>两个唯一键各管一条路径：URL 判重用于模板导入与手工补录，{@code external_no}
 * 判重用于接口接入（外部系统给号，链接可能为空）。
 */
@Profile("!test")
@Repository
public class JobPostRepositoryImpl implements JobPostRepository {

    private final JobPostMapper posts;

    public JobPostRepositoryImpl(JobPostMapper posts) {
        this.posts = posts;
    }

    @Override
    public Optional<JobPost> findBySourceKey(SourceChannel channel, String sourceUrl, String externalNo) {
        String url = trimToNull(sourceUrl);
        String ext = trimToNull(externalNo);
        JobPostPO found;
        if (url != null) {
            found = posts.selectOne(Wrappers.<JobPostPO>query()
                    .eq("source_channel", channel.code())
                    .eq("url_hash", sha256(url)));
        } else if (ext != null) {
            found = posts.selectOne(Wrappers.<JobPostPO>query()
                    .eq("source_channel", channel.code())
                    .eq("external_no", ext));
        } else {
            return Optional.empty();
        }
        return Optional.ofNullable(found).map(JobPostRepositoryImpl::toDomain);
    }

    @Override
    public JobPost save(JobPost post) {
        JobPostPO po = toPo(post);
        if (post.id() == null) {
            posts.insert(po);
            // 自增主键由 MyBatis-Plus 回填到 po.id。**必须把 id 带回**：`PostPersistService`
            // 用返回值的 id 写 `imp_row_result.post_id`，原实现直接 `return post`（id 还是 null），
            // 于是「新建成功」的每一行在逐行结果里都指向空帖子（2026-12-06 真机发现）。
            // 已被判重命中的旧帖走下面的 update 分支，id 本来就有，两条路径不能混。
            return toDomain(po);
        }
        posts.updateById(po);
        return post;
    }

    @Override
    public List<JobPost> saveAll(List<JobPost> batch) {
        List<JobPost> saved = new ArrayList<>(batch.size());
        for (JobPost post : batch) {
            saved.add(save(post));
        }
        return saved;
    }

    @Override
    public Optional<JobPost> findById(long postId) {
        return Optional.ofNullable(posts.selectById(postId)).map(JobPostRepositoryImpl::toDomain);
    }

    // --- 映射 ---

    private static JobPost toDomain(JobPostPO po) {
        SourceChannel channel = SourceChannel.of(po.sourceChannel)
                .orElseThrow(() -> new IllegalStateException("job_post.source_channel 非法：" + po.sourceChannel));
        EducationLevel education = EducationLevel.of(po.education)
                .orElseThrow(() -> new IllegalStateException("job_post.education 非法：" + po.education));
        ExperienceLevel experience = ExperienceLevel.of(po.experience)
                .orElseThrow(() -> new IllegalStateException("job_post.experience 非法：" + po.experience));
        SkillExtractState extractState = SkillExtractState.of(po.skillExtractState)
                .orElseThrow(() -> new IllegalStateException("job_post.skill_extract_state 非法：" + po.skillExtractState));
        // 全量构造：抽取簿记三字段必须一起还原，否则「补抽次数」在每次读回后归零，
        // 补抽队列会无限重试同一条帖子。
        return new JobPost(po.id, po.jobTitleId, channel, po.sourceUrl, po.externalNo,
                po.originalPublishTime, po.collectTime, po.enterpriseNameRaw, po.titleNameRaw, po.workCity,
                po.headcount, po.salaryMin, po.salaryMax, education, experience, po.jdText,
                extractState, po.snapshotVersion == null ? 1 : po.snapshotVersion,
                po.extractRetryCount == null ? 0 : po.extractRetryCount,
                po.extractNextRetryAt, po.extractAt);
    }

    private static JobPostPO toPo(JobPost post) {
        JobPostPO po = new JobPostPO();
        po.id = post.id();
        po.jobTitleId = post.jobTitleId();
        po.sourceChannel = post.sourceChannel().code();
        po.sourceUrl = post.sourceUrl();
        po.urlHash = post.sourceUrl() == null ? null : sha256(post.sourceUrl());
        po.externalNo = post.externalNo();
        po.originalPublishTime = post.originalPublishTime();
        po.collectTime = post.collectTime();
        po.enterpriseNameRaw = post.enterpriseNameRaw();
        po.titleNameRaw = post.titleNameRaw();
        po.workCity = post.workCity();
        po.headcount = post.headcount();
        po.salaryMin = post.salaryMin();
        po.salaryMax = post.salaryMax();
        po.education = post.education().code();
        po.experience = post.experience().code();
        po.jdText = post.jdText();
        po.skillExtractState = post.skillExtractState().code();
        po.extractAt = post.extractAt();
        po.extractRetryCount = post.extractRetryCount();
        po.extractNextRetryAt = post.extractNextRetryAt();
        po.snapshotVersion = post.snapshotVersion();
        po.isDeleted = 0;
        return po;
    }

    private static byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 是 JDK 必备算法，走到这里说明运行环境被裁剪过，属不可恢复的配置错误
            throw new IllegalStateException("运行环境缺少 SHA-256", e);
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
