package com.njuit.ti.collection.domain.repository;

import com.njuit.ti.collection.domain.JobPost;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;

/**
 * {@link JobPostRepository} 的内存替身（tasks 2.5.2）。
 *
 * <p>按 1.3.8 的两条唯一键判冲突，两者都要：`uk_post_url (source_channel, url_hash)`
 * 与 `uk_post_ext (source_channel, external_no)`。只判 URL 会放过「同一接口记录号
 * 换了链接」的重采（外部记录号才是接口侧稳定的那个），只判外部号会放过模板导入的重复。
 *
 * <p>**URL 在这里不做归一**：归一由 {@code DuplicateJudge.PostLevelPolicy}（2.4.2）负责，
 * 替身只比字符串。替身若也写一套归一，两处口径必然漂移，而漂移在用例里只表现为
 * 「偶尔判不出重复」，极难定位。
 *
 * <p>只在 id 为空时重建实例——插入时聚合必是初次采集态（`snapshotVersion = 1`），
 * 重建无损；更新路径（重采覆盖）原样存回，否则 `snapshotVersion` 会被抹回 1。
 */
public final class InMemoryJobPostRepository implements JobPostRepository {

    private final Map<Long, JobPost> rows = new LinkedHashMap<>();
    private long sequence = 0;

    private final java.util.Set<String> occupiedUrls = new java.util.LinkedHashSet<>();
    private int batchCalls = 0;
    private int failingBatch = -1;
    private RuntimeException injectedFailure = null;

    /**
     * 测试钩子：让第 {@code batchIndex} 次 {@link #saveAll} 调用整体抛出。
     *
     * <p>模拟「批事务提交失败」（连接中断、锁超时），用来验证调用方的降级逐行重试路径。
     * 只影响 {@code saveAll}，不影响 {@code save}——降级后逐行重写应当能成功，
     * 这正是「批失败不升级为整批失败」要证明的事。
     */
    public void failOnBatch(int batchIndex, RuntimeException failure) {
        this.failingBatch = batchIndex;
        this.injectedFailure = failure;
    }

    /** 已落库的帖子数（用例断言「不翻倍」用）。 */
    public int count() {
        return rows.size();
    }

    /** 全部帖子（tasks 4.2.3 断言回写后的聚合状态用；只读副本）。 */
    public List<JobPost> all() {
        return List.copyOf(rows.values());
    }

    /** 清空（tasks 4.2.1/4.2.3 的用例隔离用，理由同 {@code InMemoryImportTaskRepository#clear}）。 */
    public void clear() {
        rows.clear();
        occupiedUrls.clear();
        sequence = 0;
        batchCalls = 0;
        failingBatch = -1;
        injectedFailure = null;
    }

    @Override
    public Optional<JobPost> findById(long postId) {
        return Optional.ofNullable(rows.get(postId));
    }

    /**
     * 测试钩子：把一个链接标记为「已被并发写入占用」。
     *
     * <p>{@link #findBySourceKey} 仍返回空（并发方尚未提交，服务看不到），但插入时抛
     * uk_post_url 冲突——这正是 plan 5.1 说的「并发导入撞唯一键」。
     */
    public void occupyUrl(String sourceUrl) {
        if (sourceUrl != null) {
            occupiedUrls.add(sourceUrl);
        }
    }

    @Override
    public List<JobPost> saveAll(List<JobPost> posts) {
        if (posts == null) {
            throw new IllegalArgumentException("发布帖批次不能为空");
        }
        batchCalls++;
        if (batchCalls == failingBatch && injectedFailure != null) {
            throw injectedFailure;
        }
        // 事务语义：先记快照，任一失败整批回滚（含 id 序列），不留半批
        Map<Long, JobPost> snapshot = new LinkedHashMap<>(rows);
        long seqSnapshot = sequence;
        try {
            List<JobPost> saved = new ArrayList<>(posts.size());
            for (JobPost post : posts) {
                saved.add(save(post));
            }
            return saved;
        } catch (RuntimeException e) {
            rows.clear();
            rows.putAll(snapshot);
            sequence = seqSnapshot;
            throw e;
        }
    }

    @Override
    public Optional<JobPost> findBySourceKey(SourceChannel channel, String sourceUrl, String externalNo) {
        Objects.requireNonNull(channel, "来源渠道不能为空");
        String url = trimToNull(sourceUrl);
        String ext = trimToNull(externalNo);
        if (url == null && ext == null) {
            throw new IllegalArgumentException("原始链接与外部记录号至少填一个（DC-01）");
        }
        for (JobPost post : rows.values()) {
            if (post.sourceChannel() != channel) {
                continue;
            }
            if (url != null && url.equals(post.sourceUrl())) {
                return Optional.of(post);
            }
            if (ext != null && ext.equals(post.externalNo())) {
                return Optional.of(post);
            }
        }
        return Optional.empty();
    }

    @Override
    public JobPost save(JobPost post) {
        if (post == null) {
            throw new IllegalArgumentException("发布帖不能为空");
        }
        if (post.id() == null) {
            if (post.sourceUrl() != null && occupiedUrls.contains(post.sourceUrl())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "同渠道同链接已存在（UK-18，并发写入）：" + post.sourceUrl());
            }
            assertKeysAbsent(0L, post);
            JobPost saved = withId(post, ++sequence);
            rows.put(saved.id(), saved);
            return saved;
        }
        assertKeysAbsent(post.id(), post);
        rows.put(post.id(), post);
        return post;
    }

    private void assertKeysAbsent(long selfId, JobPost candidate) {
        for (JobPost existing : rows.values()) {
            if (existing.id() == selfId) {
                continue;
            }
            if (existing.sourceChannel() != candidate.sourceChannel()) {
                continue;
            }
            if (candidate.sourceUrl() != null && candidate.sourceUrl().equals(existing.sourceUrl())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "同渠道同链接已存在（UK-18）：" + candidate.sourceUrl());
            }
            if (candidate.externalNo() != null && candidate.externalNo().equals(existing.externalNo())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "同渠道同外部记录号已存在（UK-19）：" + candidate.externalNo());
            }
        }
    }

    private static JobPost withId(JobPost p, long id) {
        return new JobPost(id, p.jobTitleId(), p.sourceChannel(), p.sourceUrl(), p.externalNo(),
                p.originalPublishTime(), p.collectTime(), p.enterpriseNameRaw(), p.titleNameRaw(),
                p.workCity(), p.headcount(), p.salaryMin(), p.salaryMax(), p.education(),
                p.experience(), p.jdText(), p.skillExtractState(), p.snapshotVersion());
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
