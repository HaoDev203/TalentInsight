package com.njuit.ti.collection.domain.repository;

import com.njuit.ti.collection.domain.ImportRowResult;
import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.collection.domain.JobPost;
import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.enums.RowResult;
import com.njuit.ti.common.enums.SkillExtractState;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.TaskType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.5.2：内存替身的行为契约。
 *
 * <p>这些用例不是在测「Map 能不能 put」，而是把 2.5.2 判据里两条容易走偏的语义钉死：
 * <ol>
 *   <li>**唯一键冲突按 1.3.8 报 40901**，不是静默覆盖——覆盖会让「行数 = 导入行数」
 *       这类判据永远成立，缺陷因此不可见；</li>
 *   <li>**更新路径不重建实例**——重建会把状态机推进过的状态、`snapshotVersion`
 *       一起抹回初始值，而这在用例里只表现为「数值突然回到 1」，很难反推到替身。</li>
 * </ol>
 */
@DisplayName("2.5.2 采集域内存替身（唯一键 · 不重建）")
class InMemoryRepositoryContractTest {

    private static final LocalDateTime PUBLISH = LocalDateTime.of(2026, 11, 1, 9, 0);
    private static final LocalDateTime COLLECT = LocalDateTime.of(2026, 11, 2, 9, 0);

    @Nested
    @DisplayName("ImportTaskRepository")
    class ImportTasks {

        @Test
        @DisplayName("插入回填 id，按 id 可查回")
        void assignsIdOnInsert() {
            InMemoryImportTaskRepository repository = new InMemoryImportTaskRepository();

            ImportTask saved = repository.save(task("T-001"));

            assertThat(saved.id()).isNotNull();
            assertThat(repository.findById(saved.id())).contains(saved);
        }

        @Test
        @DisplayName("任务单号重复（uk_imp_no）抛 40901，不覆盖原行")
        void rejectsDuplicateTaskNo() {
            InMemoryImportTaskRepository repository = new InMemoryImportTaskRepository();
            repository.save(task("T-001"));

            assertThatThrownBy(() -> repository.save(task("T-001")))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.STATE_CONFLICT));
        }

        @Test
        @DisplayName("更新不重建：状态推进后再 save，状态与进度保持")
        void updateKeepsProgress() {
            InMemoryImportTaskRepository repository = new InMemoryImportTaskRepository();
            ImportTask saved = repository.save(task("T-002"));
            saved.recordRows(7, 3);

            repository.save(saved);

            ImportTask reloaded = repository.findById(saved.id()).orElseThrow();
            assertThat(reloaded.successRows()).isEqualTo(7);
            assertThat(reloaded.failedRows()).isEqualTo(3);
            assertThat(reloaded.state()).isEqualTo(saved.state());
        }
    }

    @Nested
    @DisplayName("ImportRowResultRepository")
    class RowResults {

        @Test
        @DisplayName("整批落库后行数与批次一致，且能按任务取回")
        void savesBatch() {
            InMemoryImportRowResultRepository repository = new InMemoryImportRowResultRepository();

            repository.saveAll(List.of(successRow(1L, 1, 10L), failureRow(1L, 2)));

            assertThat(repository.findByTask(1L)).hasSize(2);
            assertThat(repository.findByTask(1L)).extracting(ImportRowResult::rowNo)
                    .containsExactly(1, 2);
        }

        @Test
        @DisplayName("同任务同行号重复（uk_row）抛 40901，且整批不入库")
        void rejectsDuplicateRowKey() {
            InMemoryImportRowResultRepository repository = new InMemoryImportRowResultRepository();
            repository.saveAll(List.of(successRow(1L, 1, 10L)));

            assertThatThrownBy(() -> repository.saveAll(
                    List.of(successRow(1L, 2, 11L), successRow(1L, 1, 12L))))
                    .isInstanceOf(BusinessException.class);
            assertThat(repository.findByTask(1L)).hasSize(1);
        }

        @Test
        @DisplayName("不同任务可用同一行号")
        void rowNoIsScopedByTask() {
            InMemoryImportRowResultRepository repository = new InMemoryImportRowResultRepository();

            repository.saveAll(List.of(successRow(1L, 1, 10L), successRow(2L, 1, 20L)));

            assertThat(repository.countByTask()).containsEntry(1L, 1).containsEntry(2L, 1);
        }
    }

    @Nested
    @DisplayName("JobPostRepository")
    class JobPosts {

        @Test
        @DisplayName("同渠道同链接（uk_post_url）抛 40901")
        void rejectsDuplicateUrl() {
            InMemoryJobPostRepository repository = new InMemoryJobPostRepository();
            repository.save(post("https://a/1", null));

            assertThatThrownBy(() -> repository.save(post("https://a/1", "EXT-9")))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.STATE_CONFLICT));
        }

        @Test
        @DisplayName("同渠道同外部记录号（uk_post_ext）抛 40901，即使链接不同")
        void rejectsDuplicateExternalNo() {
            InMemoryJobPostRepository repository = new InMemoryJobPostRepository();
            repository.save(post("https://a/1", "EXT-1"));

            assertThatThrownBy(() -> repository.save(post("https://a/2", "EXT-1")))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("渠道不同则同链接不冲突（键含 source_channel）")
        void sameUrlDifferentChannelIsAllowed() {
            InMemoryJobPostRepository repository = new InMemoryJobPostRepository();
            repository.save(post(SourceChannel.RECRUITMENT_PLATFORM, "https://a/1", null));

            JobPost other = repository.save(post(SourceChannel.API_INTEGRATION, "https://a/1", null));

            assertThat(other.id()).isNotNull();
        }

        @Test
        @DisplayName("按来源键可查回：链接或外部号任一命中")
        void findsByEitherKey() {
            InMemoryJobPostRepository repository = new InMemoryJobPostRepository();
            JobPost saved = repository.save(post("https://a/1", "EXT-1"));

            assertThat(repository.findBySourceKey(SourceChannel.RECRUITMENT_PLATFORM, " https://a/1 ", null))
                    .contains(saved);
            assertThat(repository.findBySourceKey(SourceChannel.RECRUITMENT_PLATFORM, null, "EXT-1"))
                    .contains(saved);
        }

        @Test
        @DisplayName("链接与外部号同时为空是编程错误（IAE），不是「查不到」")
        void bothKeysBlankIsProgrammingError() {
            InMemoryJobPostRepository repository = new InMemoryJobPostRepository();

            assertThatThrownBy(() -> repository.findBySourceKey(
                    SourceChannel.RECRUITMENT_PLATFORM, "  ", null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("覆盖更新保持 snapshotVersion，不回落到 1")
        void updateKeepsSnapshotVersion() {
            InMemoryJobPostRepository repository = new InMemoryJobPostRepository();
            JobPost saved = repository.save(post("https://a/1", null));
            JobPost reCollected = saved.reCollected(COLLECT.plusDays(1));

            repository.save(reCollected);

            assertThat(reCollected.snapshotVersion()).isEqualTo(2);
            assertThat(repository.findBySourceKey(SourceChannel.RECRUITMENT_PLATFORM, "https://a/1", null)
                    .orElseThrow().snapshotVersion()).isEqualTo(2);
        }
    }

    // ---------------------------------------------------------------- fixtures

    private static ImportTask task(String taskNo) {
        return new ImportTask(null, taskNo, TaskType.TEMPLATE_IMPORT, SourceChannel.TEMPLATE_IMPORT,
                "岗位.xlsx", "/data/import/岗位.xlsx", 20, 1L);
    }

    private static ImportRowResult successRow(long taskId, int rowNo, long postId) {
        return new ImportRowResult(null, taskId, rowNo, RowResult.SUCCESS, null, null, null, postId);
    }

    private static ImportRowResult failureRow(long taskId, int rowNo) {
        return new ImportRowResult(null, taskId, rowNo, RowResult.FAILURE,
                "40001", "sourceUrl", "缺少原始出处", null);
    }

    private static JobPost post(String url, String externalNo) {
        return post(SourceChannel.RECRUITMENT_PLATFORM, url, externalNo);
    }

    private static JobPost post(SourceChannel channel, String url, String externalNo) {
        return new JobPost(null, 100L, channel, url, externalNo, PUBLISH, COLLECT,
                "某科技有限公司", "Java开发工程师", "南京", 2, 10000, 15000,
                EducationLevel.BACHELOR, ExperienceLevel.ONE_TO_THREE_YEARS,
                "负责后端开发", SkillExtractState.NOT_EXTRACTED, 1);
    }
}
