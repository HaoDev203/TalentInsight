package com.njuit.ti.collection.application;

import com.njuit.ti.collection.domain.ImportRowResult;
import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.collection.domain.repository.InMemoryImportRowResultRepository;
import com.njuit.ti.collection.domain.repository.InMemoryImportTaskRepository;
import com.njuit.ti.collection.domain.repository.InMemoryJobPostRepository;
import com.njuit.ti.common.enums.ImportTaskState;
import com.njuit.ti.common.enums.RowResult;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.TaskType;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 5.8.2 导入流程集成（tasks 5.8.2；SCN-01、REQ-01/03、AC-01/AC-02、BI-04）。
 *
 * <p>把 3.1 的三个真实服务按生产顺序串一遍，仓储用 2.5.2 已有的三个内存替身：
 * {@code ImportTaskService}（建任务/推状态）→ {@code RowValidator}（逐行校验）→
 * {@code PostPersistService}（入库 + 落全量逐行结果）→ {@code ImportTaskService.markStored}。
 * 这样「20 行里 3 行缺来源被拒、17 行入库、20 条 row result」不是三个互不相关的单测，
 * 而是同一次导入的三个观测量——只要中间哪一环被改成整批回退或漏写行结果，这里就会红。
 *
 * <p><b>精简边界</b>：按用户裁决只验「3 拒 / 17 入库 / 20 条逐行结果 / 任务终态」四个小点，
 * 不引入 Testcontainers、不连 Phase 5.1 虚机 MySQL、不起 Spring 上下文；「待归一区有数据 /
 * 排行不含未归一」（SDD 5.8.2 原始判据后半句）属归一域与取数侧职责，本次不扩展功能。
 *
 * <p>对应 tasks 5.8.2。
 */
@DisplayName("5.8.2 导入流程集成（20 行 · 3 拒 17 入库 · 20 条逐行结果）")
class ImportFlowIT {

    /** 缺原始出处的三行（与 RowValidatorTest.rejectsOnlyBadRowsInBatch 同一组行号）。 */
    private static final List<Integer> BAD_ROWS = List.of(4, 9, 15);

    private InMemoryImportTaskRepository taskRepository;
    private InMemoryImportRowResultRepository rowRepository;
    private InMemoryJobPostRepository postRepository;
    private ImportTaskService tasks;

    private long taskId;
    private List<RowValidator.RowVerdict> verdicts;
    private PostPersistService.PersistSummary summary;

    @BeforeEach
    void runWholeImportFlow() {
        taskRepository = new InMemoryImportTaskRepository();
        rowRepository = new InMemoryImportRowResultRepository();
        postRepository = new InMemoryJobPostRepository();
        tasks = new ImportTaskService(taskRepository, rowRepository);
        PostPersistService persist = new PostPersistService(taskRepository, postRepository, rowRepository, tagRows -> 0);
        RowValidator validator = new RowValidator();

        List<RowValidator.Row> rows = twentyRows();
        ImportTask created = tasks.create(new ImportTaskService.NewImportTask(
                TaskType.TEMPLATE_IMPORT, SourceChannel.TEMPLATE_IMPORT,
                "招聘信息模板.xlsx", "2026/11/30/flow.xlsx", 20, 7L));
        taskId = created.id();

        tasks.beginValidation(taskId);
        verdicts = validator.validate(rows);
        List<PostPersistService.PendingRow> pending = toPendingRows(rows, verdicts);
        tasks.completeValidation(taskId, countAccepted(verdicts), 20 - countAccepted(verdicts));
        tasks.beginStorage(taskId);
        summary = persist.persist(taskId, pending);
        tasks.markStored(taskId, summary.successRows(), summary.failedRows());
    }

    @Test
    @DisplayName("① 20 行逐行校验：仅 4/9/15 三行因缺 sourceUrl 被拒，其余 17 行通过")
    void onlyThreeRowsMissingSourceAreRejected() {
        assertThat(verdicts).hasSize(20);
        assertThat(verdicts.stream().filter(RowValidator.RowVerdict::accepted).count()).isEqualTo(17);
        assertThat(verdicts.stream().filter(v -> !v.accepted())
                .map(RowValidator.RowVerdict::rowNo).toList())
                .containsExactlyElementsOf(BAD_ROWS);
        assertThat(verdicts.stream().filter(v -> !v.accepted()))
                .allSatisfy(v -> {
                    assertThat(v.errorField()).isEqualTo("sourceUrl");
                    assertThat(v.errorMessage()).contains("原始出处");
                    assertThat(v.errorCode()).isEqualTo(String.valueOf(ErrorCode.PARAM_INVALID.code()));
                });
    }

    @Test
    @DisplayName("② 17 行入库：帖子数 17，且每条成功逐行结果都指向真实存在的帖子")
    void seventeenAcceptedRowsArePersistedAsPosts() {
        assertThat(summary.successRows()).isEqualTo(17);
        assertThat(summary.failedRows()).isEqualTo(3);
        assertThat(postRepository.count()).isEqualTo(17);

        List<ImportRowResult> stored = rowRepository.findByTask(taskId);
        assertThat(stored).filteredOn(r -> r.result() == RowResult.SUCCESS)
                .hasSize(17)
                .allSatisfy(r -> {
                    assertThat(r.postId()).isNotNull();
                    assertThat(postRepository.findById(r.postId())).isPresent();
                });
    }

    @Test
    @DisplayName("③ imp_row_result 恰 20 行（含被拒行），且被拒行不带 postId")
    void twentyRowResultsAreWrittenIncludingRejectedOnes() {
        List<ImportRowResult> stored = rowRepository.findByTask(taskId);

        assertThat(stored).hasSize(20);
        assertThat(stored).extracting(ImportRowResult::rowNo)
                .containsExactlyElementsOf(IntStream.rangeClosed(1, 20).boxed().toList());
        assertThat(stored).filteredOn(r -> r.result() == RowResult.FAILURE)
                .hasSize(3)
                .extracting(ImportRowResult::rowNo).containsExactlyElementsOf(BAD_ROWS);
        assertThat(stored).filteredOn(r -> r.result() == RowResult.FAILURE)
                .allSatisfy(r -> {
                    assertThat(r.postId()).isNull();
                    assertThat(r.errorField()).isEqualTo("sourceUrl");
                });
    }

    @Test
    @DisplayName("④ 3 行行级拒收不升级为整批失败：任务走成功终态，行数 17/3、进度 100%")
    void partialRejectionStillEndsInSuccessfulTask() {
        ImportTask done = taskRepository.findById(taskId).orElseThrow();

        assertThat(done.state()).isEqualTo(ImportTaskState.SUCCESS);
        assertThat(done.successRows()).isEqualTo(17);
        assertThat(done.failedRows()).isEqualTo(3);
        ImportTaskService.Progress progress = tasks.progress(taskId);
        assertThat(progress.totalRows()).isEqualTo(20);
        assertThat(progress.percent()).isEqualTo(100);
    }

    // ------------------------------------------------------------------ 夹具

    private static List<RowValidator.Row> twentyRows() {
        List<RowValidator.Row> rows = new ArrayList<>(20);
        for (int rowNo = 1; rowNo <= 20; rowNo++) {
            Map<String, String> values = completeRow(rowNo);
            if (BAD_ROWS.contains(rowNo)) {
                // 原始链接与外部记录号同时为空 = 缺原始出处（DC-01 / BI-01）
                values.remove("sourceUrl");
                values.put("externalNo", "   ");
            }
            rows.add(new RowValidator.Row(rowNo, values));
        }
        return rows;
    }

    /** 一行完全合规的数据；来源键按行号变化，避免 17 条通过行互撞唯一键。 */
    private static Map<String, String> completeRow(int rowNo) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("sourceChannel", "招聘平台公开信息");
        values.put("collectTime", "2026-11-01 10:00:00");
        values.put("sourceUrl", "https://example.com/job/" + (1000 + rowNo));
        values.put("externalNo", "EXT-" + (1000 + rowNo));
        values.put("originalPublishTime", "2026-10-30 09:00:00");
        values.put("enterpriseNameRaw", "南京某科技有限公司");
        values.put("titleNameRaw", "Java 开发工程师");
        values.put("workCity", "南京");
        values.put("headcount", "3");
        values.put("salaryMin", "15000");
        values.put("salaryMax", "25000");
        values.put("education", "本科");
        values.put("experience", "3–5 年");
        values.put("jdText", "熟悉 Spring Boot 与 MySQL");
        return values;
    }

    /** 校验结论 → 入库入参：通过行走真实的 JobPostFactory 装配，拒收行带原因。 */
    private static List<PostPersistService.PendingRow> toPendingRows(
            List<RowValidator.Row> rows, List<RowValidator.RowVerdict> verdicts) {
        List<PostPersistService.PendingRow> pending = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            RowValidator.Row row = rows.get(i);
            RowValidator.RowVerdict verdict = verdicts.get(i);
            if (verdict.accepted()) {
                SourceChannel channel = SourceChannel.of(row.values().get("sourceChannel")).orElseThrow();
                pending.add(PostPersistService.PendingRow.of(row.rowNo(),
                        JobPostFactory.assemble(1L, channel, row.values())));
            } else {
                pending.add(PostPersistService.PendingRow.rejected(
                        row.rowNo(), verdict.errorField(), verdict.errorMessage()));
            }
        }
        return pending;
    }

    private static int countAccepted(List<RowValidator.RowVerdict> verdicts) {
        return (int) verdicts.stream().filter(RowValidator.RowVerdict::accepted).count();
    }
}
