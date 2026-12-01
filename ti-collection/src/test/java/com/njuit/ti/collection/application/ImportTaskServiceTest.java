package com.njuit.ti.collection.application;

import com.njuit.ti.collection.domain.ImportRowResult;
import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.collection.domain.repository.InMemoryImportRowResultRepository;
import com.njuit.ti.collection.domain.repository.InMemoryImportTaskRepository;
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

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link ImportTaskService} 的用例（tasks 3.1.1；SCN-01、REQ-02、AC-03、plan 5.1）。
 *
 * <p>三条判据逐条落到用例里：
 * <ol>
 *   <li><b>创建即返回，不等结果</b>——{@link #create} 之后状态必为「待校验」，
 *       且不产生任何逐行结果。若某天有人为了「小批量快」加了一条同步完成分支，
 *       {@link Create#doesNotProduceAnyRowResult()} 会红；</li>
 *   <li><b>状态推进按 2.1.6 转移表</b>——跳步与终态复推都抛 40901；</li>
 *   <li><b>失败任务可定位到行号</b>——失败任务的进度视图带出失败行号。</li>
 * </ol>
 *
 * <p><b>「取消」不在本类</b>：REQ-02 只要求「受理与结果反馈」，plan 6.2 采集域四个端点
 * 也无取消，`ImportTaskState` 七态与 `ck_impt_41` 同样没有「已取消」（tasks v4.36 裁决，
 * 缺口 P-36）。因此断言里刻意不出现任何取消入口——不是漏测。
 */
@DisplayName("导入任务服务（3.1.1）")
class ImportTaskServiceTest {

    private InMemoryImportTaskRepository taskRepository;
    private InMemoryImportRowResultRepository rowRepository;
    private ImportTaskService service;

    @BeforeEach
    void setUp() {
        taskRepository = new InMemoryImportTaskRepository();
        rowRepository = new InMemoryImportRowResultRepository();
        service = new ImportTaskService(taskRepository, rowRepository);
    }

    @Nested
    @DisplayName("创建")
    class Create {

        @Test
        @DisplayName("创建后状态为「待校验」，不是任何终态")
        void returnsPendingValidationInsteadOfCompleted() {
            ImportTask task = service.create(template(20));

            assertThat(task.state()).isEqualTo(ImportTaskState.PENDING_VALIDATION);
            assertThat(task.state()).isNotIn(Set.of(
                    ImportTaskState.SUCCESS, ImportTaskState.FAILED, ImportTaskState.VALIDATION_FAILED));
            assertThat(task.finishedAt()).isNull();
        }

        @Test
        @DisplayName("创建即落库，进度可立即查询且为 0")
        void persistsTaskSoProgressIsQueryable() {
            ImportTask task = service.create(template(20));

            ImportTaskService.Progress progress = service.progress(task.id());
            assertThat(progress.taskNo()).isEqualTo(task.taskNo());
            assertThat(progress.state()).isEqualTo(ImportTaskState.PENDING_VALIDATION);
            assertThat(progress.totalRows()).isEqualTo(20);
            assertThat(progress.percent()).isZero();
            assertThat(progress.successRows()).isZero();
            assertThat(progress.failedRows()).isZero();
        }

        @Test
        @DisplayName("创建不产生任何逐行结果——没有同步完成分支")
        void doesNotProduceAnyRowResult() {
            ImportTask task = service.create(template(20));

            assertThat(rowRepository.findByTask(task.id())).isEmpty();
        }

        @Test
        @DisplayName("业务单号非空且不超过 uk_imp_no 的 32 字符")
        void assignsBusinessTaskNoWithinColumnLimit() {
            ImportTask task = service.create(template(20));

            assertThat(task.taskNo()).isNotBlank().startsWith("IMP").hasSizeLessThanOrEqualTo(32);
        }

        @Test
        @DisplayName("两次创建的单号不同（UK-19 不允许重号）")
        void assignsDistinctTaskNos() {
            String first = service.create(template(20)).taskNo();
            String second = service.create(template(20)).taskNo();

            assertThat(first).isNotEqualTo(second);
        }

        @Test
        @DisplayName("接口接入允许总行数未知，进度不做百分比")
        void acceptsUnknownTotalRowsForApiIngest() {
            ImportTask task = service.create(new ImportTaskService.NewImportTask(
                    TaskType.API_INTEGRATION, SourceChannel.API_INTEGRATION,
                    null, null, null, 7L));

            assertThat(task.totalRows()).isNull();
            assertThat(service.progress(task.id()).percent()).isZero();
        }
    }

    @Nested
    @DisplayName("状态推进")
    class Transition {

        @Test
        @DisplayName("正常链路：待校验 → 校验中 → 待入库 → 入库中 → 成功")
        void walksFullHappyPath() {
            ImportTask task = service.create(template(20));
            long id = task.id();

            assertThat(service.beginValidation(id).state()).isEqualTo(ImportTaskState.VALIDATING);
            assertThat(service.completeValidation(id, 20, 0).state())
                    .isEqualTo(ImportTaskState.PENDING_STORAGE);
            assertThat(service.beginStorage(id).state()).isEqualTo(ImportTaskState.STORING);

            ImportTask done = service.markStored(id, 20, 0);
            assertThat(done.state()).isEqualTo(ImportTaskState.SUCCESS);
            assertThat(done.finishedAt()).isNotNull();
            assertThat(done.startedAt()).isNotNull();
        }

        @Test
        @DisplayName("3 行拒收、17 行入库仍是「成功」——行级受理不等于整批失败")
        void treatsPartialRejectionAsSuccess() {
            long id = service.create(template(20)).id();
            service.beginValidation(id);

            ImportTask afterValidation = service.completeValidation(id, 17, 3);
            assertThat(afterValidation.state())
                    .as("有拒收行也必须进「待入库」，不能落「校验失败」（AC-02）")
                    .isEqualTo(ImportTaskState.PENDING_STORAGE);

            service.beginStorage(id);
            ImportTask done = service.markStored(id, 17, 3);

            assertThat(done.state()).isEqualTo(ImportTaskState.SUCCESS);
            assertThat(done.successRows()).isEqualTo(17);
            assertThat(done.failedRows()).isEqualTo(3);
            assertThat(service.progress(id).percent()).isEqualTo(100);
        }

        @Test
        @DisplayName("跳步被拒：待校验直接进入库，抛 40901")
        void rejectsSkippedStep() {
            long id = service.create(template(20)).id();

            assertThatThrownBy(() -> service.beginStorage(id))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.STATE_CONFLICT));
        }

        @Test
        @DisplayName("终态不可再推进")
        void rejectsTransitionFromTerminalState() {
            long id = service.create(template(20)).id();
            service.beginValidation(id);
            service.completeValidation(id, 20, 0);
            service.beginStorage(id);
            service.markStored(id, 20, 0);

            assertThatThrownBy(() -> service.beginValidation(id))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.STATE_CONFLICT));
        }

        @Test
        @DisplayName("格式级错误整批拒绝，落「校验失败」并带原因")
        void batchFormatErrorEndsInValidationFailed() {
            long id = service.create(template(20)).id();
            service.beginValidation(id);

            ImportTask rejected = service.rejectBatch(id, "模板缺少「职位名称」列，无法解析表头");

            assertThat(rejected.state()).isEqualTo(ImportTaskState.VALIDATION_FAILED);
            assertThat(rejected.errorSummary()).contains("职位名称");
            assertThat(rejected.finishedAt()).isNotNull();
        }

        @Test
        @DisplayName("入库阶段不可恢复错误落「失败」")
        void storageErrorEndsInFailed() {
            long id = service.create(template(20)).id();
            service.beginValidation(id);
            service.completeValidation(id, 0, 0);
            service.beginStorage(id);

            ImportTask failed = service.fail(id, "数据库连接中断，第 2 批提交失败");

            assertThat(failed.state()).isEqualTo(ImportTaskState.FAILED);
            assertThat(failed.errorSummary()).contains("第 2 批");
        }
    }

    @Nested
    @DisplayName("进度与失败定位")
    class Progress {

        @Test
        @DisplayName("百分比随已处理行推进，向下取整")
        void reportsPercentFromRecordedRows() {
            long id = service.create(template(20)).id();
            service.beginValidation(id);

            assertThat(service.progress(id).percent()).isZero();
            service.completeValidation(id, 10, 0);
            assertThat(service.progress(id).percent()).isEqualTo(50);
            service.beginStorage(id);
            service.markStored(id, 15, 5);
            assertThat(service.progress(id).percent()).isEqualTo(100);
        }

        @Test
        @DisplayName("失败任务可定位到具体行号")
        void locatesFailedRowsByRowNo() {
            long id = service.create(template(20)).id();
            rowRepository.saveAll(List.of(
                    new ImportRowResult(null, id, 4, RowResult.FAILURE,
                            "40001", "originUrl", "缺少原始出处（BI-01）", null),
                    new ImportRowResult(null, id, 9, RowResult.FAILURE,
                            "40001", "collectedAt", "缺少采集时间（BI-01）", null)));

            service.beginValidation(id);
            service.rejectBatch(id, "整批拒绝：文件损坏");

            assertThat(service.progress(id).failedRowNos()).containsExactly(4, 9);
        }

        @Test
        @DisplayName("成功任务的进度不带失败行号")
        void successfulTaskHasNoFailedRowNos() {
            long id = service.create(template(20)).id();
            service.beginValidation(id);
            service.completeValidation(id, 20, 0);
            service.beginStorage(id);
            service.markStored(id, 20, 0);

            assertThat(service.progress(id).failedRowNos()).isEmpty();
        }

        @Test
        @DisplayName("任务不存在抛 40401")
        void throwsNotFoundForUnknownTask() {
            assertThatThrownBy(() -> service.progress(999L))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.NOT_FOUND));
        }
    }

    private static ImportTaskService.NewImportTask template(int totalRows) {
        return new ImportTaskService.NewImportTask(TaskType.TEMPLATE_IMPORT, SourceChannel.TEMPLATE_IMPORT,
                "招聘信息模板.xlsx", "2026/11/30/abc.xlsx", totalRows, 7L);
    }
}
