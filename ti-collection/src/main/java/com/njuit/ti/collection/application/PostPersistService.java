package com.njuit.ti.collection.application;

import com.njuit.ti.collection.domain.ImportRowResult;
import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.collection.domain.JobPost;
import com.njuit.ti.collection.domain.repository.ImportRowResultRepository;
import com.njuit.ti.collection.domain.repository.ImportTaskRepository;
import com.njuit.ti.collection.domain.repository.JobPostRepository;
import com.njuit.ti.collection.infra.mapper.PostSkillTagMapper;
import com.njuit.ti.collection.infra.po.PostSkillTagRow;
import com.njuit.ti.common.enums.ImportTaskState;
import com.njuit.ti.common.enums.RowResult;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 逐行入库服务（tasks 3.1.8；SCN-01、REQ-03、AC-01/AC-09、BI-02/BI-04、plan 5.1、3.7）。
 *
 * <p><b>行级受理在持久层也要成立。</b>plan 5.1：每 500 行一个事务，某批提交失败时
 * 该批降级逐行重试、只拒收冲突行，其余批次照常。整批原子与 AC-02 的「3 拒 17 过」
 * 不可能同时成立——真正要防的不是「部分入库」，而是「部分**静默**入库」，
 * 所以每一行都要在 `imp_row_result` 留一条。
 *
 * <p><b>只有本服务写 `job_post`。</b>没有月度需求、没有排行、没有归一的写入入口：
 * 未归一不生成需求（BI-04）由归一确认（3.2.x）与取数侧保证，不在采集侧承担。
 *
 * <p><b>判重按来源键，命中即覆盖。</b>来源键 = (渠道, 原始链接, 外部记录号)，
 * 由端口 {@code findBySourceKey} 判定（其内部复用 2.4.2 的归一口径）。命中后走
 * {@link JobPost#overwrittenBy}：保留 id、采纳新内容、版本 +1——AC-04 的「10 条不翻倍」
 * 与「内容确实更新了」同时成立。
 *
 * <p>对应 tasks 3.1.8。
 */
@Service
public final class PostPersistService {

    /** plan 5.1：每批 500 行一个事务。 */
    static final int BATCH_SIZE = 500;

    private static final String ROW_ERROR_CODE = String.valueOf(ErrorCode.PARAM_INVALID.code());
    private static final Logger log = LoggerFactory.getLogger(PostPersistService.class);

    private final ImportTaskRepository taskRepository;
    private final JobPostRepository jobPostRepository;
    private final ImportRowResultRepository rowResultRepository;
    private final PostSkillTagMapper postSkillTags;

    public PostPersistService(ImportTaskRepository taskRepository,
                              JobPostRepository jobPostRepository,
                              ImportRowResultRepository rowResultRepository,
                              PostSkillTagMapper postSkillTags) {
        this.taskRepository = requireArg(taskRepository, "导入任务仓储不能为空");
        this.jobPostRepository = requireArg(jobPostRepository, "发布帖仓储不能为空");
        this.rowResultRepository = requireArg(rowResultRepository, "逐行结果仓储不能为空");
        this.postSkillTags = requireArg(postSkillTags, "帖子标签写入不能为空");
    }

    /**
     * 把一批已校验的行写入主题库，并落全量逐行结果。
     *
     * <p>入参同时容纳「通过」与「拒收」两种行：`imp_row_result` 的行数必须等于导入行数
     * （tasks 3.1.8 判据），把拒收行留给调用方另存会让两个写入点争同一个唯一键
     * `uk_row (task_id, row_no)`。
     *
     * @throws BusinessException 40401 任务不存在；40901 任务不在「入库中」
     */
    public PersistSummary persist(long taskId, List<PendingRow> rows) {
        return persist(taskId, rows, Map.of());
    }

    /**
     * 带打标结果的入库（v4.91，REQ-50）。
     *
     * <p>标签只对**成功入库**的行写：拒收行没有 post_id，写关联会指向不存在的帖。
     * 打标本身失败（{@code RowTags.error} 非空）不影响这一行的成功与否——AC-73 要求
     * 导入照常完成，失败原因写进 {@code tag_error} 由界面显示。
     *
     * @param tagsByRow 行号 → 判定结果；缺行视为未打标（不补、不猜）
     */
    public PersistSummary persist(long taskId, List<PendingRow> rows,
                                  Map<Integer, ImportTaggingService.RowTags> tagsByRow) {
        ImportTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "导入任务不存在"));
        if (task.state() != ImportTaskState.STORING) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "导入任务不在「入库中」，当前为 %s", task.state().code());
        }
        if (rows == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "待入库的行不能为空");
        }
        Map<Integer, ImportTaggingService.RowTags> tags = tagsByRow == null ? Map.of() : tagsByRow;

        List<ImportRowResult> results = new ArrayList<>(rows.size());
        List<PendingRow> accepted = new ArrayList<>(rows.size());
        int successRows = 0;
        int failedRows = 0;

        for (PendingRow row : rows) {
            if (row.rejected()) {
                results.add(new ImportRowResult(null, taskId, row.rowNo(), RowResult.FAILURE,
                        ROW_ERROR_CODE, row.rejectField(), row.rejectReason(), null, null, null));
                failedRows++;
            } else {
                accepted.add(row);
            }
        }

        for (int from = 0; from < accepted.size(); from += BATCH_SIZE) {
            List<PendingRow> batch = accepted.subList(from, Math.min(from + BATCH_SIZE, accepted.size()));
            int[] counts = writeBatch(taskId, batch, results, tags);
            successRows += counts[0];
            failedRows += counts[1];
        }

        results.sort(Comparator.comparingInt(ImportRowResult::rowNo));
        rowResultRepository.saveAll(results);

        task.recordRows(successRows, failedRows);
        taskRepository.save(task);

        return new PersistSummary(successRows, failedRows, List.copyOf(results));
    }

    /**
     * 写一批；批事务失败时降级逐行重试。
     *
     * @return {@code [成功数, 失败数]}
     */
    private int[] writeBatch(long taskId, List<PendingRow> batch, List<ImportRowResult> results,
                             Map<Integer, ImportTaggingService.RowTags> tags) {
        List<JobPost> prepared = new ArrayList<>(batch.size());
        for (PendingRow row : batch) {
            prepared.add(prepare(row.post()));
        }
        try {
            List<JobPost> saved = jobPostRepository.saveAll(prepared);
            // 先写标签再落行结果：标签写入的失败原因要能跟着这一行走（AC-73）
            Map<Integer, String> tagErrors = writeTags(saved, batch, tags);
            for (int i = 0; i < batch.size(); i++) {
                int rowNo = batch.get(i).rowNo();
                results.add(success(taskId, rowNo, saved.get(i).id(), tags.get(rowNo), tagErrors.get(rowNo)));
            }
            return new int[]{batch.size(), 0};
        } catch (RuntimeException batchFailure) {
            return retryRowByRow(taskId, batch, results, tags);
        }
    }

    /** 批失败后的逐行重试：成功照记，冲突/其他异常只拒收该行。 */
    private int[] retryRowByRow(long taskId, List<PendingRow> batch, List<ImportRowResult> results,
                                Map<Integer, ImportTaggingService.RowTags> tags) {
        int success = 0;
        int failed = 0;
        for (PendingRow row : batch) {
            try {
                JobPost saved = jobPostRepository.save(prepare(row.post()));
                Map<Integer, String> tagErrors = writeTags(List.of(saved), List.of(row), tags);
                results.add(success(taskId, row.rowNo(), saved.id(), tags.get(row.rowNo()),
                        tagErrors.get(row.rowNo())));
                success++;
            } catch (RuntimeException e) {
                results.add(new ImportRowResult(null, taskId, row.rowNo(), RowResult.FAILURE,
                        errorCodeOf(e), null, messageOf(e), null, null, null));
                failed++;
            }
        }
        return new int[]{success, failed};
    }

    /**
     * 写帖子—标签关联。**不抛异常**：打标是附加信息，写不进去只能记在该行上，
     * 不能把已经入库的帖子回滚掉（AC-73「导入照常完成」）。
     *
     * <p>批插失败降级逐行重试：单条 INSERT 在 InnoDB 里是原子的，不会留下半批——
     * 前提是「一条多行 INSERT」本身要么全成要么全败，这正是本方法能安全重试的原因。
     *
     * @return 行号 → 写入失败原因（成功的行为空）
     */
    private Map<Integer, String> writeTags(List<JobPost> saved, List<PendingRow> batch,
                                           Map<Integer, ImportTaggingService.RowTags> tags) {
        Map<Integer, String> errors = new HashMap<>();
        if (tags == null || tags.isEmpty() || saved.size() != batch.size()) {
            return errors;
        }
        List<PostSkillTagRow> all = new ArrayList<>();
        for (int i = 0; i < batch.size(); i++) {
            all.addAll(tagRowsOf(saved.get(i).id(), tags.get(batch.get(i).rowNo())));
        }
        if (all.isEmpty()) {
            return errors;
        }
        try {
            postSkillTags.insertBatch(all);
            return errors;
        } catch (RuntimeException e) {
            log.warn("批量写 post_skill_tag 失败（{} 条），降级逐行重试：{}", all.size(), messageOf(e));
        }
        for (int i = 0; i < batch.size(); i++) {
            int rowNo = batch.get(i).rowNo();
            List<PostSkillTagRow> one = tagRowsOf(saved.get(i).id(), tags.get(rowNo));
            if (one.isEmpty()) {
                continue;
            }
            try {
                postSkillTags.insertBatch(one);
            } catch (RuntimeException e) {
                log.error("行 {} 的标签写入失败（post {}）：{}", rowNo, saved.get(i).id(), messageOf(e));
                errors.put(rowNo, "标签写入失败：" + messageOf(e));
            }
        }
        return errors;
    }

    /** 命中才生成关联行；未命中/未打标都返回空列表（两者靠 tag_error 区分，不靠这里）。 */
    private static List<PostSkillTagRow> tagRowsOf(Long postId, ImportTaggingService.RowTags tags) {
        if (postId == null || tags == null || !tags.hit()) {
            return List.of();
        }
        List<PostSkillTagRow> rows = new ArrayList<>(tags.hits().size());
        for (ImportTaggingService.TagHit hit : tags.hits()) {
            rows.add(new PostSkillTagRow(postId, hit.tagId(), hit.evidence()));
        }
        return rows;
    }

    /** 判重命中则覆盖（保留 id、采纳新内容、版本 +1），否则原样新建。 */
    private JobPost prepare(JobPost draft) {
        return jobPostRepository
                .findBySourceKey(draft.sourceChannel(), draft.sourceUrl(), draft.externalNo())
                .map(existing -> existing.overwrittenBy(draft))
                .orElse(draft);
    }

    /**
     * 成功行的逐行结果：打标结果只影响 {@code tag_names} / {@code tag_error} 两列，
     * 不参与成功判定。
     */
    private static ImportRowResult success(long taskId, int rowNo, Long postId,
                                           ImportTaggingService.RowTags tags, String tagError) {
        String names = tags == null ? null : tags.tagNames();
        String error = tagError != null ? tagError : (tags == null ? null : tags.error());
        return new ImportRowResult(null, taskId, rowNo, RowResult.SUCCESS, null, null, null, postId,
                names, error);
    }

    private static String errorCodeOf(RuntimeException e) {
        if (e instanceof BusinessException businessException) {
            return String.valueOf(businessException.getErrorCode().code());
        }
        return String.valueOf(ErrorCode.SYSTEM_ERROR.code());
    }

    private static String messageOf(RuntimeException e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? "入库失败：" + e.getClass().getSimpleName() : message;
    }

    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    /**
     * 待入库的一行：要么带已校验通过的聚合，要么带校验阶段的拒收原因。
     *
     * <p>两者互斥，由工厂方法 {@link #of} / {@link #rejected} 保证——若允许「既有帖子又有原因」，
     * `imp_row_result` 就会出现成功行挂错误码的矛盾记录。
     */
    public record PendingRow(int rowNo, JobPost post, String rejectField, String rejectReason) {

        public static PendingRow of(int rowNo, JobPost post) {
            if (post == null) {
                throw new IllegalArgumentException("通过校验的行必须带发布帖");
            }
            return new PendingRow(rowNo, post, null, null);
        }

        public static PendingRow rejected(int rowNo, String field, String reason) {
            if (reason == null || reason.isBlank()) {
                throw new IllegalArgumentException("拒收行必须给出原因（AC-09）");
            }
            return new PendingRow(rowNo, null, field == null ? null : field.trim(), reason.trim());
        }

        public boolean rejected() {
            return post == null;
        }
    }

    /**
     * 入库结果。
     *
     * @param rowResults 按行号升序的全量逐行结果（已落库，返回供调用方/导出复用）
     */
    public record PersistSummary(int successRows, int failedRows, List<ImportRowResult> rowResults) {
    }
}
