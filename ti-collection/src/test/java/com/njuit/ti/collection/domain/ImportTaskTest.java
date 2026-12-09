package com.njuit.ti.collection.domain;

import com.njuit.ti.common.enums.ImportTaskState;
import com.njuit.ti.common.enums.RowResult;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.TaskType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.3.1：状态流转合法/非法、进度百分比单调不减、失败必带错误明细引用。
 *
 * <p>状态与转移表本身在 2.1.6 已由 {@link ImportTaskState} 落地，这里验的是**聚合怎么用它**：
 * 一是所有状态变更都必须过转移表（任务对象不留 public setter，否则服务层可以绕过校验直接改字段）；
 * 二是进度必须单调——行计数回退意味着同一批文件被重复解析，会让「成功 19 行」虚高。
 *
 * <p>{@code 成功} 不等于「100% 入库」：行级受理下部分行拒收仍是成功任务（见 {@link ImportTaskState}
 * 类注释与 AC-02），故进度允许停在 100% 而 {@code failed_rows > 0}。
 */
@DisplayName("2.3.1 导入任务（imp_task · CK-41 · plan 5.1）")
class ImportTaskTest {

    @Test
    @DisplayName("沿管道单向推进：待校验 → 校验中 → 待入库 → 入库中 → 成功")
    void legalPathFollowsPipeline() {
        ImportTask task = task(10);
        assertThat(task.state()).isEqualTo(ImportTaskState.PENDING_VALIDATION);

        task.transitTo(ImportTaskState.VALIDATING);
        task.transitTo(ImportTaskState.PENDING_STORAGE);
        task.transitTo(ImportTaskState.STORING);
        task.transitTo(ImportTaskState.SUCCESS);

        assertThat(task.state()).isEqualTo(ImportTaskState.SUCCESS);
        assertThat(task.finishedAt()).isNotNull();
    }

    @Test
    @DisplayName("跳步被拒为 40901，且状态不被改写")
    void illegalTransitionRejected() {
        ImportTask task = task(10);

        assertThatThrownBy(() -> task.transitTo(ImportTaskState.SUCCESS))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.STATE_CONFLICT);

        assertThat(task.state()).isEqualTo(ImportTaskState.PENDING_VALIDATION);
    }

    @Test
    @DisplayName("进度百分比单调不减；行计数回退被拒")
    void progressNeverGoesBackwards() {
        ImportTask task = task(10);
        task.transitTo(ImportTaskState.VALIDATING);

        task.recordRows(4, 1);
        assertThat(task.progressPercent()).isEqualTo(50);

        task.recordRows(9, 1);
        assertThat(task.progressPercent()).isEqualTo(100);

        // 回到 4 行 = 重复解析同一批，会让成功行虚高
        assertThatThrownBy(() -> task.recordRows(3, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(task.progressPercent()).isEqualTo(100);
    }

    @Test
    @DisplayName("成功 + 失败行数不得超过总行数")
    void rowCountsCannotExceedTotal() {
        ImportTask task = task(10);
        task.transitTo(ImportTaskState.VALIDATING);

        assertThatThrownBy(() -> task.recordRows(10, 1))
                .isInstanceOf(IllegalArgumentException.class);

        // 总数未知（total_rows 可空，接口接入边解析边入库）时不设上限
        ImportTask streaming = new ImportTask(null, "IMP20261130002", TaskType.API_INTEGRATION,
                SourceChannel.API_INTEGRATION, null, null, null, 7L);
        streaming.transitTo(ImportTaskState.VALIDATING);
        streaming.recordRows(10, 1);
        assertThat(streaming.successRows()).isEqualTo(10);
        assertThat(streaming.progressPercent()).isZero();
    }

    @Test
    @DisplayName("失败必带错误明细引用：裸转 FAILED 被拒，fail(原因) 才可落终态")
    void failureRequiresErrorReference() {
        ImportTask task = task(10);
        task.transitTo(ImportTaskState.VALIDATING);
        task.transitTo(ImportTaskState.PENDING_STORAGE);
        task.transitTo(ImportTaskState.STORING);

        assertThatThrownBy(() -> task.transitTo(ImportTaskState.FAILED))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(task.state()).isEqualTo(ImportTaskState.STORING);

        task.fail("目标库连接超时，逐行明细见 imp_row_result");
        assertThat(task.state()).isEqualTo(ImportTaskState.FAILED);
        assertThat(task.errorSummary()).contains("超时");
        assertThat(task.finishedAt()).isNotNull();
    }

    @Test
    @DisplayName("任务级失败原因超长按 error_summary 列宽（1000）截断，带标记")
    void taskFailureReasonIsCappedToColumnWidth() {
        ImportTask task = task(10);
        task.transitTo(ImportTaskState.VALIDATING);
        task.transitTo(ImportTaskState.PENDING_STORAGE);
        task.transitTo(ImportTaskState.STORING);

        task.fail("r".repeat(1200));
        assertThat(task.errorSummary()).hasSize(ImportTask.LENGTH_ERROR_SUMMARY);
        assertThat(task.errorSummary()).endsWith("…（截断）");
        assertThat(task.state()).isEqualTo(ImportTaskState.FAILED);
    }

    @Test
    @DisplayName("文件名与存储路径成对；单给其一被拒")
    void filePairIsAtomic() {
        assertThatThrownBy(() -> new ImportTask(null, "IMP-1", TaskType.TEMPLATE_IMPORT,
                SourceChannel.TEMPLATE_IMPORT, "岗位.xlsx", null, 10, 7L))
                .isInstanceOf(IllegalArgumentException.class);
        // 手工补录两者皆空
        assertThat(new ImportTask(null, "IMP-2", TaskType.MANUAL_ENTRY, SourceChannel.MANUAL_ENTRY,
                null, null, 10, 7L).fileName()).isNull();
    }

    @Nested
    @DisplayName("2.3.1 逐行结果（imp_row_result 整表，含成功行）")
    class RowResults {

        @Test
        @DisplayName("成功行必须指向入库帖子，且不得携带错误码")
        void successRowCarriesPostAndNoError() {
            ImportRowResult row = new ImportRowResult(null, 1L, 3, RowResult.SUCCESS,
                    null, null, null, 900L);
            assertThat(row.postId()).isEqualTo(900L);

            assertThatThrownBy(() -> new ImportRowResult(null, 1L, 3, RowResult.SUCCESS,
                    null, null, null, null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new ImportRowResult(null, 1L, 3, RowResult.SUCCESS,
                    "SOURCE_MISSING", "sourceUrl", "缺来源", 900L))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("失败行三要素至少给出原因，且不挂 post_id（AC-09）")
        void failureRowMustCarryReason() {
            assertThatThrownBy(() -> new ImportRowResult(null, 1L, 4, RowResult.FAILURE,
                    null, null, null, null))
                    .isInstanceOf(IllegalArgumentException.class);

            ImportRowResult row = new ImportRowResult(null, 1L, 4, RowResult.FAILURE,
                    "SOURCE_MISSING", "sourceUrl", "第 4 行缺原始链接", null);
            assertThat(row.errorField()).isEqualTo("sourceUrl");
            assertThat(row.errorCode()).isEqualTo("SOURCE_MISSING");

            assertThatThrownBy(() -> new ImportRowResult(null, 1L, 4, RowResult.FAILURE,
                    "SOURCE_MISSING", "sourceUrl", "缺来源", 900L))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("行号从 1 起")
        void rowNoStartsAtOne() {
            assertThatThrownBy(() -> new ImportRowResult(null, 1L, 0, RowResult.SUCCESS,
                    null, null, null, 900L))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("超长 tag_error 按列宽截断（200 字符 + 标记），不再把整批结果写库炸成 Data truncation")
        void overlongTagErrorIsCappedToColumnWidth() {
            // 2026-12-09 线上复现：模型报错原文超过 tag_error 的 VARCHAR(200)，
            // saveAll 全量行结果失败，20 行全部丢失、任务打到「失败」
            String modelError = "模型返回解析失败：" + "x".repeat(300);
            ImportRowResult row = new ImportRowResult(null, 1L, 1, RowResult.SUCCESS,
                    null, null, null, 900L, null, modelError);

            assertThat(row.tagError()).hasSize(ImportRowResult.LENGTH_TAG_ERROR);
            assertThat(row.tagError()).endsWith("…（截断）");
            // 截断不改变成功行语义：打标失败不影响该行的成功判定（AC-73）
            assertThat(row.postId()).isEqualTo(900L);
        }

        @Test
        @DisplayName("error_message / error_field / tag_names 各按 DDL 列宽截断；未超长原样保留")
        void variableLengthFieldsAreCappedToColumnWidths() {
            ImportRowResult row = new ImportRowResult(null, 1L, 2, RowResult.FAILURE,
                    "SOURCE_MISSING", "f".repeat(80), "m".repeat(600), null);

            assertThat(row.errorField()).hasSize(ImportRowResult.LENGTH_ERROR_FIELD);
            assertThat(row.errorMessage()).hasSize(ImportRowResult.LENGTH_ERROR_MESSAGE);
            assertThat(row.errorMessage()).endsWith("…（截断）");

            ImportRowResult hit = new ImportRowResult(null, 1L, 3, RowResult.SUCCESS,
                    null, null, null, 901L, "t".repeat(600), null);
            assertThat(hit.tagNames()).hasSize(ImportRowResult.LENGTH_TAG_NAMES);

            // 未超长：原样保留（不带标记）
            ImportRowResult normal = new ImportRowResult(null, 1L, 4, RowResult.FAILURE,
                    "SOURCE_MISSING", "sourceUrl", "缺少原始出处", null);
            assertThat(normal.errorMessage()).isEqualTo("缺少原始出处");
            assertThat(normal.tagError()).isNull();
        }
    }

    private static ImportTask task(int totalRows) {
        return new ImportTask(null, "IMP20261130001", TaskType.TEMPLATE_IMPORT,
                SourceChannel.TEMPLATE_IMPORT, "岗位采集模板.xlsx", "/upload/2026/11/tpl.xlsx",
                totalRows, 7L);
    }
}
