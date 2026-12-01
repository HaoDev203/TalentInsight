package com.njuit.ti.governance.domain;

import com.njuit.ti.common.enums.IssueStatus;
import com.njuit.ti.common.enums.QualityIssueType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.3.5：问题类型三值、处理结果必填、台账**只增不删且问题事实列不可改**。
 *
 * <p>「只增不改」的正确落点不是「没有任何 setter」——台账必须有处理入口，否则「处理」这个动作
 * 无处落脚（v4.16 的 C3 订正）。真正的边界是：
 * <b>问题事实列</b>（问题类型 / 对象表 / 记录 / 字段 / 描述 / 清洗前后值）构造后恒定，
 * 可写列只有 {@code status / handlerId / handledAt / handleResult} 四列；
 * 多次处理的历史进 {@code sys_op_log}，不在这张表里堆版本。
 */
@DisplayName("2.3.5 质量问题台账（dq_issue · CK-47/48 · REQ-06/09）")
class DqIssueTest {

    private static final String DESCRIPTION = "原始链接缺失，无法回溯来源";
    private static final String BEFORE = "  ";

    @Test
    @DisplayName("问题类型三值，与 AC-07/08/09 三类检测一一对应")
    void issueTypeHasThreeValues() {
        assertThat(QualityIssueType.values())
                .extracting(QualityIssueType::code)
                .containsExactly("缺失", "重复", "异常");
    }

    @Test
    @DisplayName("处理结果必填；未结案状态不可直接写结论")
    void handleResultIsMandatory() {
        DqIssue issue = issue();
        assertThatThrownBy(() -> issue.handle(9L, IssueStatus.HANDLED, "   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> issue.handle(9L, IssueStatus.PENDING, "不该有结论"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(issue.status()).isEqualTo(IssueStatus.PENDING);
    }

    @Test
    @DisplayName("处理只写 status/handlerId/handledAt/handleResult 四列，事实列恒定")
    void handleOnlyTouchesFourColumns() {
        DqIssue issue = issue();

        issue.startProcessing(9L);
        assertThat(issue.status()).isEqualTo(IssueStatus.PROCESSING);
        assertThat(issue.handledAt()).isNull();
        assertThat(issue.handleResult()).isNull();

        issue.handle(9L, IssueStatus.HANDLED, "已补全来源链接并重导");

        assertThat(issue.status()).isEqualTo(IssueStatus.HANDLED);
        assertThat(issue.handlerId()).isEqualTo(9L);
        assertThat(issue.handledAt()).isNotNull();
        assertThat(issue.handleResult()).contains("重导");

        // 事实列一项都不许动
        assertThat(issue.issueType()).isEqualTo(QualityIssueType.MISSING);
        assertThat(issue.targetTable()).isEqualTo("job_post");
        assertThat(issue.recordId()).isEqualTo(1024L);
        assertThat(issue.fieldName()).isEqualTo("source_url");
        assertThat(issue.description()).isEqualTo(DESCRIPTION);
        assertThat(issue.beforeValue()).isEqualTo(BEFORE);
    }

    @Test
    @DisplayName("已结案不得二次结案（历史走 sys_op_log，不覆盖结论）")
    void settledCannotBeResettled() {
        DqIssue issue = issue();
        issue.handle(9L, IssueStatus.IGNORED, "样本帖，保留");

        assertThatThrownBy(() -> issue.handle(10L, IssueStatus.HANDLED, "换个结论"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(issue.handleResult()).isEqualTo("样本帖，保留");
    }

    @Test
    @DisplayName("类上无 delete/remove、无 public setter")
    void immutableSurface() {
        Method[] methods = DqIssue.class.getMethods();
        assertThat(Arrays.stream(methods).map(Method::getName)
                .filter(n -> n.equals("delete") || n.equals("remove"))
                .toList()).isEmpty();

        assertThat(Arrays.stream(methods)
                .filter(m -> m.getParameterCount() == 1)
                .map(Method::getName)
                .filter(n -> n.startsWith("set") && n.length() > 3
                        && Character.isUpperCase(n.charAt(3)))
                .toList()).isEmpty();
    }

    @Test
    @DisplayName("重复问题可无 recordId（指向保留帖时为 NULL）；人工发现可无 ruleId")
    void nullableReferences() {
        DqIssue duplicate = new DqIssue(null, null, null, QualityIssueType.DUPLICATE,
                "job_post", null, null, "同企业同岗位同月出现 3 条", null, null);
        assertThat(duplicate.recordId()).isNull();
        assertThat(duplicate.ruleId()).isNull();
    }

    @Test
    @DisplayName("描述必填、问题对象表必填")
    void factsAreRequired() {
        assertThatThrownBy(() -> new DqIssue(null, null, null, QualityIssueType.MISSING,
                " ", null, "f", " ", null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DqIssue(null, null, null, QualityIssueType.MISSING,
                null, null, "f", DESCRIPTION, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static DqIssue issue() {
        return new DqIssue(null, 3L, 7L, QualityIssueType.MISSING,
                "job_post", 1024L, "source_url", DESCRIPTION, BEFORE, null);
    }
}
