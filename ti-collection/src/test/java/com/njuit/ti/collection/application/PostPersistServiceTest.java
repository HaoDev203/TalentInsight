package com.njuit.ti.collection.application;

import com.njuit.ti.collection.domain.ImportRowResult;
import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.collection.domain.JobPost;
import com.njuit.ti.collection.domain.repository.InMemoryImportRowResultRepository;
import com.njuit.ti.collection.domain.repository.InMemoryImportTaskRepository;
import com.njuit.ti.collection.domain.repository.InMemoryJobPostRepository;
import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.enums.ImportTaskState;
import com.njuit.ti.common.enums.RowResult;
import com.njuit.ti.common.enums.SkillExtractState;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.TaskType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link PostPersistService} 的用例（tasks 3.1.7；SCN-01、REQ-03、AC-04、BI-02/BI-04、plan 5.1/3.7）。
 *
 * <p>四组判据：
 * <ol>
 *   <li><b>批失败不升级为整批失败</b>——某批提交异常后，先前批次已提交的行仍在，
 *       该批降级逐行重试，只拒收冲突行；</li>
 *   <li><b>重复导入命中即更新</b>——`snapshotVersion + 1`，不新增行（AC-04 的「10 条不翻倍」）；</li>
 *   <li><b>逐行结果全量留痕</b>——`imp_row_result` 行数 = 导入行数（含被拒行）；</li>
 *   <li><b>「未归一不生成月度需求」不在本服务</b>——本服务只写 `job_post`；BI-04 由归一确认
 *       （3.2.x）与取数侧保证。tasks 3.1.7 原文把这条写在这里，与「业务模块零类引用」冲突
 *       （`ti-collection` 里没有 demand 相关类型），已按裁决改为「构造参数不含跨域写入口」（P-37）。</li>
 * </ol>
 */
@DisplayName("入库服务（3.1.7）")
class PostPersistServiceTest {

    private static final java.util.concurrent.atomic.AtomicLong TASK_SEQ =
            new java.util.concurrent.atomic.AtomicLong();

    private InMemoryImportTaskRepository taskRepository;
    private InMemoryJobPostRepository postRepository;
    private InMemoryImportRowResultRepository rowRepository;
    private PostPersistService service;

    @BeforeEach
    void setUp() {
        taskRepository = new InMemoryImportTaskRepository();
        postRepository = new InMemoryJobPostRepository();
        rowRepository = new InMemoryImportRowResultRepository();
        service = new PostPersistService(taskRepository, postRepository, rowRepository, tagRows -> 0);
    }

    @Nested
    @DisplayName("分批与降级")
    class Batching {

        @Test
        @DisplayName("某批事务失败：先前批次已提交，该批降级逐行重试后仍全部入库")
        void keepsCommittedBatchesAndRetriesRowByRow() {
            long taskId = storingTask(600);
            postRepository.failOnBatch(2, new BusinessException(ErrorCode.SYSTEM_ERROR, "模拟第 2 批事务失败"));

            PostPersistService.PersistSummary summary = service.persist(taskId, rows(600));

            assertThat(postRepository.count()).as("第 1 批 500 + 第 2 批逐行 100").isEqualTo(600);
            assertThat(summary.successRows()).isEqualTo(600);
            assertThat(summary.failedRows()).isZero();
        }

        @Test
        @DisplayName("批提交撞唯一键：降级逐行后只拒收冲突行")
        void downgradesToRowByRowAndRejectsOnlyConflicts() {
            long taskId = storingTask(501);
            // 模拟「并发导入已先占了这个链接」：判重查询看不到（未提交），插入时撞 uk_post_url
            postRepository.occupyUrl("https://example.com/job/501");

            PostPersistService.PersistSummary summary = service.persist(taskId, rows(501));

            assertThat(postRepository.count()).isEqualTo(500);
            assertThat(summary.successRows()).isEqualTo(500);
            assertThat(summary.failedRows()).isEqualTo(1);

            ImportRowResult conflict = summary.rowResults().stream()
                    .filter(r -> r.result() == RowResult.FAILURE).findFirst().orElseThrow();
            assertThat(conflict.rowNo()).isEqualTo(501);
            assertThat(conflict.errorMessage()).contains("已存在");
        }
    }

    @Nested
    @DisplayName("重复导入")
    class Recollect {

        @Test
        @DisplayName("命中同链接：快照版本 +1，不新增行")
        void incrementsSnapshotVersionOnRecollect() {
            service.persist(storingTask(10), rows(10));

            // 重复导入是一次新任务（重传走新任务，不原地复活），来源键相同即命中覆盖
            PostPersistService.PersistSummary second = service.persist(storingTask(10), rows(10));

            assertThat(postRepository.count()).isEqualTo(10);
            assertThat(second.successRows()).isEqualTo(10);
            assertThat(second.rowResults()).allSatisfy(r ->
                    assertThat(r.result()).isEqualTo(RowResult.SUCCESS));
            assertThat(postRepository.findBySourceKey(SourceChannel.RECRUITMENT_PLATFORM,
                    "https://example.com/job/1", null).orElseThrow().snapshotVersion()).isEqualTo(2);
        }

        @Test
        @DisplayName("AC-04：10 条新数据导入两次仍是 10 条")
        void tenRowsImportedTwiceStayTen() {
            service.persist(storingTask(10), rows(10));
            service.persist(storingTask(10), rows(10));

            assertThat(postRepository.count()).isEqualTo(10);
        }
    }

    @Nested
    @DisplayName("逐行结果")
    class RowResults {

        @Test
        @DisplayName("结果行数 = 导入行数，含被 RowValidator 拒收的行")
        void writesOneResultPerRowIncludingRejected() {
            long taskId = storingTask(20);
            List<PostPersistService.PendingRow> rows = new ArrayList<>(rows(17));
            rows.add(PostPersistService.PendingRow.rejected(18, "sourceUrl", "缺少原始出处（BI-01）"));
            rows.add(PostPersistService.PendingRow.rejected(19, "collectTime", "缺少采集时间（BI-01）"));
            rows.add(PostPersistService.PendingRow.rejected(20, "sourceUrl", "缺少原始出处（BI-01）"));

            PostPersistService.PersistSummary summary = service.persist(taskId, rows);

            assertThat(summary.successRows()).isEqualTo(17);
            assertThat(summary.failedRows()).isEqualTo(3);
            assertThat(rowRepository.findByTask(taskId)).hasSize(20);
        }

        @Test
        @DisplayName("成功行指向入库的帖子，失败行不带 postId")
        void linksSuccessRowsToPersistedPosts() {
            long taskId = storingTask(2);
            List<PostPersistService.PendingRow> rows = List.of(
                    PostPersistService.PendingRow.of(1, post(1)),
                    PostPersistService.PendingRow.rejected(2, "sourceUrl", "缺少原始出处（BI-01）"));

            service.persist(taskId, rows);

            List<ImportRowResult> stored = rowRepository.findByTask(taskId);
            assertThat(stored).filteredOn(r -> r.result() == RowResult.SUCCESS)
                    .allSatisfy(r -> assertThat(r.postId()).isNotNull());
            assertThat(stored).filteredOn(r -> r.result() == RowResult.FAILURE)
                    .allSatisfy(r -> {
                        assertThat(r.postId()).isNull();
                        assertThat(r.rowNo()).isEqualTo(2);
                        assertThat(r.errorField()).isEqualTo("sourceUrl");
                    });
        }

        @Test
        @DisplayName("回写任务行数，任务可据此进入成功")
        void updatesTaskCounters() {
            long taskId = storingTask(20);
            List<PostPersistService.PendingRow> rows = new ArrayList<>(rows(17));
            rows.add(PostPersistService.PendingRow.rejected(18, "sourceUrl", "缺少原始出处"));
            rows.add(PostPersistService.PendingRow.rejected(19, "sourceUrl", "缺少原始出处"));
            rows.add(PostPersistService.PendingRow.rejected(20, "sourceUrl", "缺少原始出处"));

            service.persist(taskId, rows);

            ImportTask task = taskRepository.findById(taskId).orElseThrow();
            assertThat(task.successRows()).isEqualTo(17);
            assertThat(task.failedRows()).isEqualTo(3);
        }
    }

    @Nested
    @DisplayName("边界")
    class Guards {

        @Test
        @DisplayName("任务不存在抛 40401")
        void unknownTaskThrowsNotFound() {
            assertThatThrownBy(() -> service.persist(999L, rows(1)))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.NOT_FOUND));
        }

        @Test
        @DisplayName("任务不在「入库中」时拒绝写入")
        void requiresStoringState() {
            long taskId = pendingTask(10).id();

            assertThatThrownBy(() -> service.persist(taskId, rows(1)))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.STATE_CONFLICT));
        }

        @Test
        @DisplayName("本服务的依赖全部在采集域内，没有跨域写入口")
        void hasNoCrossDomainWriter() {
            Constructor<?> ctor = PostPersistService.class.getConstructors()[0];

            assertThat(ctor.getParameterTypes())
                    .as("P-37：未归一不生成月度需求由取数侧保证，本服务不得持有 demand 写入口")
                    .allSatisfy(t -> assertThat(t.getName()).startsWith("com.njuit.ti.collection"));
        }
    }

    // ------------------------------------------------------------------ 测试夹具

    private long storingTask(int totalRows) {
        ImportTask task = pendingTask(totalRows);
        task.transitTo(ImportTaskState.VALIDATING);
        task.recordRows(0, 0);
        task.transitTo(ImportTaskState.PENDING_STORAGE);
        task.transitTo(ImportTaskState.STORING);
        taskRepository.save(task);
        return task.id();
    }

    private ImportTask pendingTask(int totalRows) {
        return taskRepository.save(new ImportTask(null, "IMP-T-" + TASK_SEQ.incrementAndGet(), TaskType.TEMPLATE_IMPORT,
                SourceChannel.TEMPLATE_IMPORT, "招聘信息模板.xlsx", "2026/11/30/t.xlsx", totalRows, 7L));
    }

    /** 每行一条互不重复的帖子（rowNo 即业务键），便于断言行数与冲突行定位。 */
    private static List<PostPersistService.PendingRow> rows(int count) {
        List<PostPersistService.PendingRow> rows = new ArrayList<>(count);
        for (int rowNo = 1; rowNo <= count; rowNo++) {
            rows.add(PostPersistService.PendingRow.of(rowNo, post(rowNo)));
        }
        return rows;
    }

    private static JobPost post(int key) {
        return new JobPost(null, 1L, SourceChannel.RECRUITMENT_PLATFORM,
                "https://example.com/job/" + key, "EXT-" + key,
                LocalDateTime.of(2026, 10, 1, 9, 0), LocalDateTime.of(2026, 11, 1, 10, 0),
                "南京某科技有限公司" + key, "Java 开发工程师", "南京",
                1, 10000, 20000, EducationLevel.BACHELOR, ExperienceLevel.THREE_TO_FIVE_YEARS,
                "熟悉 Spring Boot", SkillExtractState.NOT_EXTRACTED, 1);
    }
}
