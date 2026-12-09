package com.njuit.ti.collection.application;

import com.njuit.ti.collection.domain.ImportRowResult;
import com.njuit.ti.collection.domain.JobPost;
import com.njuit.ti.collection.domain.repository.InMemoryImportRowResultRepository;
import com.njuit.ti.collection.domain.repository.InMemoryImportTaskRepository;
import com.njuit.ti.collection.domain.repository.InMemoryJobPostRepository;
import com.njuit.ti.common.enums.ImportTaskState;
import com.njuit.ti.common.enums.RowResult;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.TaskType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link ApiIngestService} 的用例（tasks 3.1.11；SCN-01、REQ-01、AC-03、plan 5.1）。
 *
 * <p>判据只有一条硬的：<b>同一脏数据经两条入口必须得到相同的拒收原因</b>。
 * 所以 {@link Consistency#givesIdenticalReasonAsTemplateImport()} 拿模板导入路径
 * （{@link RowValidator} 直接校验）的文案与接口路径落库的 `error_message` 逐字比对，
 * 而不是各自断言「非空」——后者在两条路径文案不同时依然会绿。
 *
 * <p>{@link Consistency#writesIntoSameThemeLibrary()} 证明第二条：接口接入不另建表、
 * 不另开写入路径，落的就是同一张 `job_post`。
 */
@DisplayName("接口接入服务（3.1.11）")
class ApiIngestServiceTest {

    private InMemoryImportTaskRepository taskRepository;
    private InMemoryJobPostRepository postRepository;
    private InMemoryImportRowResultRepository rowRepository;
    private ApiIngestService service;

    @BeforeEach
    void setUp() {
        taskRepository = new InMemoryImportTaskRepository();
        postRepository = new InMemoryJobPostRepository();
        rowRepository = new InMemoryImportRowResultRepository();
        PostPersistService persistService = new PostPersistService(taskRepository, postRepository, rowRepository, tagRows -> 0);
        service = new ApiIngestService(new RowValidator(), persistService);
    }

    @Nested
    @DisplayName("一致性")
    class Consistency {

        @Test
        @DisplayName("同一脏数据：接口接入与模板导入给出逐字相同的拒收原因")
        void givesIdenticalReasonAsTemplateImport() {
            Map<String, String> dirty = completeRecord();
            dirty.remove("sourceUrl");
            dirty.put("externalNo", "");

            String templateReason = new RowValidator()
                    .validate(List.of(new RowValidator.Row(1, dirty)))
                    .get(0).errorMessage();

            long taskId = storingTask(1);
            PostPersistService.PersistSummary summary = service.ingest(taskId,
                    List.of(new ApiIngestService.ApiRecord(1, 42L, dirty)));

            assertThat(summary.rowResults()).hasSize(1);
            assertThat(summary.rowResults().get(0).errorMessage())
                    .as("两条入口必须共用 RowValidator，否则同一条数据一边能进一边不能")
                    .isEqualTo(templateReason);
        }

        @Test
        @DisplayName("接口接入写入同一张 job_post")
        void writesIntoSameThemeLibrary() {
            long taskId = storingTask(1);

            service.ingest(taskId, List.of(new ApiIngestService.ApiRecord(1, 42L, completeRecord())));

            assertThat(postRepository.count()).isEqualTo(1);
            JobPost saved = postRepository.findBySourceKey(SourceChannel.API_INTEGRATION,
                    "https://api.example.com/jobs/1", null).orElseThrow();
            assertThat(saved.jobTitleId()).isEqualTo(42L);
        }

        @Test
        @DisplayName("与原样使用 PostPersistService 的入库结果一致")
        void matchesDirectPersistBehaviour() {
            long taskId = storingTask(2);

            PostPersistService.PersistSummary summary = service.ingest(taskId, List.of(
                    new ApiIngestService.ApiRecord(1, 42L, completeRecord()),
                    new ApiIngestService.ApiRecord(2, 42L, completeRecord())));

            assertThat(summary.successRows()).isEqualTo(2);
            assertThat(summary.failedRows()).isZero();
            assertThat(rowRepository.findByTask(taskId)).hasSize(2)
                    .allSatisfy(r -> assertThat(r.result()).isEqualTo(RowResult.SUCCESS));
        }
    }

    @Nested
    @DisplayName("拒收留痕")
    class Traces {

        @Test
        @DisplayName("非法来源拒收并逐行留痕，其余行照常入库")
        void rejectsAndLeavesTrace() {
            long taskId = storingTask(3);
            Map<String, String> dirty = completeRecord();
            dirty.remove("collectTime");

            PostPersistService.PersistSummary summary = service.ingest(taskId, List.of(
                    new ApiIngestService.ApiRecord(1, 42L, completeRecord()),
                    new ApiIngestService.ApiRecord(2, 42L, dirty),
                    new ApiIngestService.ApiRecord(3, 42L, completeRecord())));

            assertThat(summary.successRows()).isEqualTo(2);
            assertThat(summary.failedRows()).isEqualTo(1);

            List<ImportRowResult> stored = rowRepository.findByTask(taskId);
            assertThat(stored).hasSize(3);
            assertThat(stored).filteredOn(r -> r.result() == RowResult.FAILURE)
                    .singleElement()
                    .satisfies(r -> {
                        assertThat(r.rowNo()).isEqualTo(2);
                        assertThat(r.errorField()).isEqualTo("collectTime");
                        assertThat(r.postId()).isNull();
                    });
        }

        @Test
        @DisplayName("入参为 null 抛 40001")
        void rejectsNullRecords() {
            long taskId = storingTask(1);

            assertThatThrownBy(() -> service.ingest(taskId, null))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.PARAM_INVALID));
        }

        @Test
        @DisplayName("空批次不报错、不产生行结果")
        void acceptsEmptyBatch() {
            long taskId = storingTask(0);

            PostPersistService.PersistSummary summary = service.ingest(taskId, List.of());

            assertThat(summary.successRows()).isZero();
            assertThat(summary.failedRows()).isZero();
            assertThat(rowRepository.findByTask(taskId)).isEmpty();
        }
    }

    // ------------------------------------------------------------------ 测试夹具

    private long storingTask(int totalRows) {
        var task = taskRepository.save(new com.njuit.ti.collection.domain.ImportTask(null,
                "IMP-API-" + System.nanoTime(), TaskType.API_INTEGRATION, SourceChannel.API_INTEGRATION,
                null, null, totalRows, 7L));
        task.transitTo(ImportTaskState.VALIDATING);
        task.recordRows(0, 0);
        task.transitTo(ImportTaskState.PENDING_STORAGE);
        task.transitTo(ImportTaskState.STORING);
        taskRepository.save(task);
        return task.id();
    }

    private static Map<String, String> completeRecord() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("sourceChannel", "接口接入");
        values.put("collectTime", "2026-11-01 10:00:00");
        values.put("sourceUrl", "https://api.example.com/jobs/1");
        values.put("originalPublishTime", "2026-10-30 09:00:00");
        values.put("enterpriseNameRaw", "南京某科技有限公司");
        values.put("titleNameRaw", "Java 开发工程师");
        values.put("workCity", "南京");
        values.put("headcount", "2");
        values.put("salaryMin", "15000");
        values.put("salaryMax", "25000");
        values.put("education", "本科");
        values.put("experience", "3–5 年");
        values.put("jdText", "熟悉 Spring Boot");
        return values;
    }
}
